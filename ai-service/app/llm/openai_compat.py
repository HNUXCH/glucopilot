"""OpenAI 兼容协议的 LLM Provider（DeepSeek / Qwen / OpenAI / vLLM 等）。

实现要点
--------
* 使用 ``httpx.AsyncClient`` 发起流式请求，手工解析 SSE（``data: {...}``）；
* 支持 ``tools`` / ``tool_choice`` 与流式 ``tool_calls`` 增量拼接；
* 统一错误映射为 :class:`LLMError`，由编排层决定降级策略；
* 部分自建服务不支持 ``stream_options.include_usage``，遇到 400 自动去掉并重试一次。
"""

from __future__ import annotations

import json
import logging
from typing import Any, AsyncIterator

import httpx

from app.llm.base import (
    ChatChunk,
    ChatMessage,
    ChatResult,
    LLMError,
    LLMProvider,
    ToolCall,
    ToolSchema,
    Usage,
)

logger = logging.getLogger("app.llm.openai_compat")

#: SSE 中表示结束的哨兵值
_SSE_DONE = "[DONE]"


class OpenAICompatProvider(LLMProvider):
    """兼容 OpenAI ``/chat/completions`` 协议的 Provider。"""

    supports_tools = True
    supports_llm = True

    def __init__(
        self,
        *,
        provider_name: str,
        base_url: str,
        api_key: str,
        model: str,
        timeout_seconds: float = 30.0,
        default_temperature: float = 0.3,
        default_max_tokens: int = 900,
        include_usage: bool = True,
    ) -> None:
        if not base_url:
            raise ValueError("base_url 不能为空")
        if not api_key:
            raise ValueError("api_key 不能为空")
        if not model:
            raise ValueError("model 不能为空")

        self.name = provider_name
        self.model = model
        self.default_temperature = default_temperature
        self.default_max_tokens = default_max_tokens
        self.include_usage = include_usage

        base = base_url.rstrip("/")
        for suffix in ("/chat/completions", "/completions"):
            if base.endswith(suffix):
                base = base[: -len(suffix)]
                break

        self._client = httpx.AsyncClient(
            base_url=base,
            timeout=httpx.Timeout(timeout_seconds, connect=min(10.0, timeout_seconds)),
            headers={
                "Authorization": f"Bearer {api_key}",
                "Content-Type": "application/json",
                "Accept": "text/event-stream",
            },
        )

    # ------------------------------------------------------------------
    # 公共接口
    # ------------------------------------------------------------------
    async def stream_chat(
        self,
        messages: list[ChatMessage],
        *,
        tools: list[ToolSchema] | None = None,
        temperature: float | None = None,
        max_tokens: int | None = None,
    ) -> AsyncIterator[ChatChunk]:
        """流式调用；工具调用参数会在流结束时一次性产出。"""
        payload = self._build_payload(
            messages,
            tools=tools,
            temperature=temperature,
            max_tokens=max_tokens,
            stream=True,
        )
        if self.include_usage:
            payload["stream_options"] = {"include_usage": True}

        emitted = False
        try:
            async for chunk in self._stream_once(payload):
                emitted = True
                yield chunk
            return
        except LLMError as exc:
            # 自建服务可能不认识 stream_options，去掉后重试一次（仅当尚未输出）
            if (
                not emitted
                and exc.status_code == 400
                and "stream_options" in exc.message.lower()
            ):
                logger.warning("上游不支持 stream_options，已降级重试")
                payload.pop("stream_options", None)
                async for chunk in self._stream_once(payload):
                    yield chunk
                return
            raise

    async def complete(
        self,
        messages: list[ChatMessage],
        *,
        tools: list[ToolSchema] | None = None,
        temperature: float | None = None,
        max_tokens: int | None = None,
    ) -> ChatResult:
        """非流式调用，用于 Agent 工具规划。"""
        payload = self._build_payload(
            messages,
            tools=tools,
            temperature=temperature,
            max_tokens=max_tokens,
            stream=False,
        )
        try:
            response = await self._client.post("/chat/completions", json=payload)
        except httpx.TimeoutException as exc:
            raise LLMError("llm_timeout", f"LLM 请求超时: {exc}", retryable=True) from exc
        except httpx.HTTPError as exc:
            raise LLMError("llm_connection_error", f"LLM 连接失败: {exc}", retryable=True) from exc

        if response.status_code >= 400:
            raise _http_error(response.status_code, response.text)

        try:
            data = response.json()
            choice = (data.get("choices") or [{}])[0]
            message = choice.get("message") or {}
        except (ValueError, IndexError, AttributeError) as exc:
            raise LLMError("llm_bad_response", f"LLM 返回结构异常: {exc}") from exc

        tool_calls = [
            ToolCall.from_openai(item, fallback_index=index)
            for index, item in enumerate(message.get("tool_calls") or [])
        ]
        return ChatResult(
            content=str(message.get("content") or ""),
            tool_calls=tool_calls,
            usage=_parse_usage(data.get("usage")),
            finish_reason=choice.get("finish_reason"),
        )

    async def close(self) -> None:
        """关闭 HTTP 连接池。"""
        await self._client.aclose()

    # ------------------------------------------------------------------
    # 内部实现
    # ------------------------------------------------------------------
    def _build_payload(
        self,
        messages: list[ChatMessage],
        *,
        tools: list[ToolSchema] | None,
        temperature: float | None,
        max_tokens: int | None,
        stream: bool,
    ) -> dict[str, Any]:
        """构造请求体。"""
        payload: dict[str, Any] = {
            "model": self.model,
            "messages": [message.to_openai() for message in messages],
            "stream": stream,
            "temperature": self.default_temperature if temperature is None else temperature,
            "max_tokens": self.default_max_tokens if max_tokens is None else max_tokens,
        }
        if tools:
            payload["tools"] = tools
            payload["tool_choice"] = "auto"
        return payload

    async def _stream_once(self, payload: dict[str, Any]) -> AsyncIterator[ChatChunk]:
        """执行一次流式请求并解析 SSE。"""
        tool_buffers: dict[int, dict[str, str]] = {}
        finish_reason: str | None = None
        usage: Usage | None = None
        try:
            async with self._client.stream("POST", "/chat/completions", json=payload) as response:
                if response.status_code >= 400:
                    body = (await response.aread()).decode("utf-8", errors="replace")
                    raise _http_error(response.status_code, body)

                async for data in _iter_sse_data(response):
                    if data == _SSE_DONE:
                        break
                    try:
                        event = json.loads(data)
                    except ValueError:
                        logger.warning("忽略无法解析的 SSE 数据: %.120s", data)
                        continue

                    if event.get("usage"):
                        usage = _parse_usage(event["usage"])

                    choices = event.get("choices") or []
                    if not choices:
                        continue
                    choice = choices[0]
                    finish_reason = choice.get("finish_reason") or finish_reason
                    delta = choice.get("delta") or {}

                    text = delta.get("content") or ""
                    if text:
                        yield ChatChunk(delta=text)

                    for item in delta.get("tool_calls") or []:
                        _accumulate_tool_call(tool_buffers, item)
        except httpx.TimeoutException as exc:
            raise LLMError("llm_timeout", f"LLM 流式请求超时: {exc}", retryable=True) from exc
        except httpx.HTTPError as exc:
            raise LLMError("llm_connection_error", f"LLM 流式连接失败: {exc}", retryable=True) from exc

        tool_calls: list[ToolCall] = []
        for index in sorted(tool_buffers):
            buffer = tool_buffers[index]
            tool_calls.append(
                ToolCall.from_openai(
                    {
                        "id": buffer.get("id") or f"call_{index}",
                        "function": {
                            "name": buffer.get("name") or "",
                            "arguments": buffer.get("arguments") or "{}",
                        },
                    },
                    fallback_index=index,
                )
            )

        yield ChatChunk(
            delta="",
            tool_calls=tool_calls,
            finish_reason=finish_reason or ("tool_calls" if tool_calls else "stop"),
            usage=usage,
        )


async def _iter_sse_data(response: httpx.Response) -> AsyncIterator[str]:
    """从 SSE 响应中逐条产出 ``data:`` 内容。

    同时兼容事件被拆成多行 ``data:`` 的情况（按空行聚合）。
    """
    buffer: list[str] = []
    async for line in response.aiter_lines():
        if line == "":
            if buffer:
                yield "\n".join(buffer)
                buffer.clear()
            continue
        if line.startswith(":"):
            # SSE 注释 / 心跳
            continue
        if line.startswith("data:"):
            buffer.append(line[5:].lstrip())
    if buffer:
        yield "\n".join(buffer)


def _accumulate_tool_call(buffers: dict[int, dict[str, str]], item: dict[str, Any]) -> None:
    """把流式返回的 tool_call 增量拼接到缓冲区。"""
    index = int(item.get("index", 0) or 0)
    buffer = buffers.setdefault(index, {"id": "", "name": "", "arguments": ""})
    if item.get("id"):
        buffer["id"] = str(item["id"])
    function = item.get("function") or {}
    if function.get("name"):
        buffer["name"] = str(function["name"])
    if function.get("arguments"):
        buffer["arguments"] += str(function["arguments"])


def _parse_usage(payload: dict[str, Any] | None) -> Usage:
    """解析 usage 字段，缺失时返回零值。"""
    if not payload:
        return Usage()
    return Usage(
        prompt_tokens=int(payload.get("prompt_tokens") or 0),
        completion_tokens=int(payload.get("completion_tokens") or 0),
    )


def _http_error(status_code: int, body: str) -> LLMError:
    """把上游 HTTP 错误映射为带错误码的 :class:`LLMError`。"""
    snippet = (body or "").strip().replace("\n", " ")[:300]
    if status_code in (401, 403):
        code, retryable = "llm_auth_failed", False
    elif status_code == 429:
        code, retryable = "llm_rate_limited", True
    elif status_code >= 500:
        code, retryable = "llm_upstream_error", True
    else:
        code, retryable = "llm_bad_request", False
    return LLMError(
        code,
        f"LLM 上游返回 HTTP {status_code}: {snippet}",
        status_code=status_code,
        retryable=retryable,
    )
