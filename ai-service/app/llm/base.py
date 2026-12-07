"""LLM Provider 抽象层与通用数据结构。

设计目标
--------
* 业务层（Agent 编排）只依赖 :class:`LLMProvider`，不关心 DeepSeek / OpenAI / Mock；
* 流式与非流式统一为 :class:`ChatChunk` / :class:`ChatResult`；
* 真实 LLM 与离线模板生成分别实现 :class:`LLMProvider` 与 :class:`AnswerComposer`，
  二者可自由组合，从而天然支持"LLM 故障 → 模板降级"。
"""

from __future__ import annotations

import json
import math
from abc import ABC, abstractmethod
from dataclasses import dataclass, field
from typing import Any, AsyncIterator, ClassVar, Literal

Role = Literal["system", "user", "assistant", "tool"]
ToolSchema = dict[str, Any]


class LLMError(RuntimeError):
    """LLM 调用失败（超时、鉴权、限流、协议异常等）。

    Attributes:
        code: 机器可读错误码，如 ``llm_timeout``，用于 SSE ``error`` 事件。
        status_code: 上游 HTTP 状态码（若有）。
        retryable: 是否值得重试。
    """

    def __init__(
        self,
        code: str,
        message: str,
        *,
        status_code: int | None = None,
        retryable: bool = False,
    ) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.status_code = status_code
        self.retryable = retryable


@dataclass(slots=True)
class Usage:
    """Token 用量。"""

    prompt_tokens: int = 0
    completion_tokens: int = 0

    @property
    def total_tokens(self) -> int:
        """总 token 数。"""
        return self.prompt_tokens + self.completion_tokens

    def merged_with(self, other: "Usage") -> "Usage":
        """合并两次调用的用量（工具规划 + 最终生成）。"""
        return Usage(
            prompt_tokens=self.prompt_tokens + other.prompt_tokens,
            completion_tokens=self.completion_tokens + other.completion_tokens,
        )


@dataclass(slots=True)
class ToolCall:
    """一次函数调用请求。"""

    id: str
    name: str
    arguments: dict[str, Any] = field(default_factory=dict)
    raw_arguments: str = ""

    @classmethod
    def from_openai(cls, payload: dict[str, Any], *, fallback_index: int = 0) -> "ToolCall":
        """从 OpenAI ``tool_calls`` 结构构造；参数 JSON 解析失败时留空。"""
        function = payload.get("function") or {}
        raw_arguments = function.get("arguments") or "{}"
        arguments: dict[str, Any] = {}
        if isinstance(raw_arguments, dict):
            arguments = raw_arguments
        else:
            try:
                parsed = json.loads(raw_arguments)
                if isinstance(parsed, dict):
                    arguments = parsed
            except (TypeError, ValueError):
                arguments = {}
        return cls(
            id=str(payload.get("id") or f"call_{fallback_index}"),
            name=str(function.get("name") or ""),
            arguments=arguments,
            raw_arguments=raw_arguments if isinstance(raw_arguments, str) else json.dumps(raw_arguments),
        )


@dataclass(slots=True)
class ChatMessage:
    """统一的消息结构，可序列化为 OpenAI 协议格式。"""

    role: Role
    content: str = ""
    name: str | None = None
    tool_call_id: str | None = None
    tool_calls: list[ToolCall] = field(default_factory=list)

    def to_openai(self) -> dict[str, Any]:
        """序列化为 OpenAI Chat Completions 消息。"""
        payload: dict[str, Any] = {"role": self.role, "content": self.content}
        if self.name:
            payload["name"] = self.name
        if self.role == "tool" and self.tool_call_id:
            payload["tool_call_id"] = self.tool_call_id
        if self.tool_calls:
            payload["tool_calls"] = [
                {
                    "id": call.id,
                    "type": "function",
                    "function": {
                        "name": call.name,
                        "arguments": call.raw_arguments
                        or json.dumps(call.arguments, ensure_ascii=False),
                    },
                }
                for call in self.tool_calls
            ]
            payload["content"] = self.content or None
        return payload


@dataclass(slots=True)
class ChatChunk:
    """流式响应中的一个增量块。"""

    delta: str = ""
    tool_calls: list[ToolCall] = field(default_factory=list)
    finish_reason: str | None = None
    usage: Usage | None = None


@dataclass(slots=True)
class ChatResult:
    """非流式响应结果（用于工具规划）。"""

    content: str = ""
    tool_calls: list[ToolCall] = field(default_factory=list)
    usage: Usage = field(default_factory=Usage)
    finish_reason: str | None = None


@dataclass(slots=True)
class Citation:
    """用于生成答案的知识库引用。"""

    doc_id: str
    title: str
    category: str
    score: float
    snippet: str


@dataclass(slots=True)
class ToolObservation:
    """一次工具调用的观测结果（供模板生成与 Prompt 拼装）。"""

    name: str
    ok: bool
    arguments: dict[str, Any] = field(default_factory=dict)
    data: Any = None
    error: str | None = None
    latency_ms: float = 0.0


@dataclass(slots=True)
class AnswerContext:
    """模板化回答所需的全部上下文。

    由 Agent 编排层组装，Mock 模板生成器消费；真实 LLM 的 Prompt
    拼装也会复用同一份上下文，确保两条链路信息一致。
    """

    question: str
    intent: str
    citations: list[Citation] = field(default_factory=list)
    tool_results: list[ToolObservation] = field(default_factory=list)
    profile: dict[str, Any] | None = None
    nickname: str | None = None
    diabetes_type: str | None = None
    target_low: float = 3.9
    target_high: float = 10.0
    emergency_severity: str = "none"
    emergency_signals: list[str] = field(default_factory=list)
    injection_detected: bool = False
    dosage_requested: bool = False
    is_greeting: bool = False


class LLMProvider(ABC):
    """LLM Provider 抽象基类。"""

    name: ClassVar[str] = "base"
    #: 是否支持 OpenAI function calling
    supports_tools: ClassVar[bool] = True
    #: 是否为真实 LLM（False 表示离线 mock）
    supports_llm: ClassVar[bool] = True

    @abstractmethod
    async def stream_chat(
        self,
        messages: list[ChatMessage],
        *,
        tools: list[ToolSchema] | None = None,
        temperature: float | None = None,
        max_tokens: int | None = None,
    ) -> AsyncIterator[ChatChunk]:
        """流式对话。实现方需保证生成器结束后资源已释放。"""
        raise NotImplementedError
        yield ChatChunk()  # pragma: no cover - 让类型检查器知道这是异步生成器

    @abstractmethod
    async def complete(
        self,
        messages: list[ChatMessage],
        *,
        tools: list[ToolSchema] | None = None,
        temperature: float | None = None,
        max_tokens: int | None = None,
    ) -> ChatResult:
        """非流式对话（工具规划阶段使用）。"""
        raise NotImplementedError

    async def close(self) -> None:
        """释放底层连接资源。"""
        return None


class AnswerComposer(ABC):
    """离线 / 降级场景下的确定性答案生成器。"""

    @abstractmethod
    def compose(self, ctx: AnswerContext) -> str:
        """根据上下文生成完整中文回答。"""

    async def stream_answer(self, ctx: AnswerContext, *, chunk_size: int = 24) -> AsyncIterator[ChatChunk]:
        """把完整回答切分为增量块，模拟流式输出。"""
        text = self.compose(ctx)
        for start in range(0, len(text), chunk_size):
            yield ChatChunk(delta=text[start : start + chunk_size])


def estimate_tokens(text: str) -> int:
    """粗略估算 token 数：中文按 1 字≈1 token，其他按 4 字符≈1 token。

    仅在上游未返回 usage 时作为兜底，避免前端展示空用量。
    """
    if not text:
        return 0
    chinese = sum(1 for char in text if "\u4e00" <= char <= "\u9fff")
    others = len(text) - chinese
    return max(1, chinese + math.ceil(others / 4))
