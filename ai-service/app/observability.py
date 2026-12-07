"""可观测性：结构化 JSON 日志 + 请求级 ``trace_id``。

实现方式
--------
* 使用 :mod:`contextvars` 保存当前请求的 trace_id，异步任务之间自动隔离；
* 自定义 :class:`logging.Formatter` 输出单行 JSON，便于被 Loki / ELK 采集；
* 中间件为每个 HTTP 请求生成 trace_id，并透传到响应头 ``X-Trace-Id``。
"""

from __future__ import annotations

import json
import logging
import sys
import time
import uuid
from contextvars import ContextVar, Token
from datetime import datetime
from typing import Any

from starlette.middleware.base import BaseHTTPMiddleware, RequestResponseEndpoint
from starlette.requests import Request
from starlette.responses import Response

#: 当前请求/任务的 trace_id；未初始化时为 ``"-"``
_TRACE_ID: ContextVar[str] = ContextVar("trace_id", default="-")


def new_trace_id() -> str:
    """生成 16 位十六进制 trace_id。"""
    return uuid.uuid4().hex[:16]


def get_trace_id() -> str:
    """读取当前上下文中的 trace_id。"""
    return _TRACE_ID.get()


def set_trace_id(trace_id: str) -> Token[str]:
    """设置当前上下文的 trace_id，返回可用于恢复的 token。"""
    return _TRACE_ID.set(trace_id)


def reset_trace_id(token: Token[str]) -> None:
    """恢复设置 trace_id 之前的上下文。"""
    _TRACE_ID.reset(token)


class JsonLogFormatter(logging.Formatter):
    """把日志记录格式化为单行 JSON，自动附带 trace_id 与业务字段。"""

    def format(self, record: logging.LogRecord) -> str:
        payload: dict[str, Any] = {
            "ts": datetime.now().astimezone().isoformat(timespec="milliseconds"),
            "level": record.levelname,
            "logger": record.name,
            "message": record.getMessage(),
            "trace_id": get_trace_id(),
        }
        # 业务方通过 logging 的 extra={"extra_fields": {...}} 注入结构化字段
        for key, value in getattr(record, "extra_fields", {}).items():
            payload.setdefault(key, value)
        if record.exc_info:
            payload["exception"] = self.formatException(record.exc_info)
        return json.dumps(payload, ensure_ascii=False, default=str)


def configure_logging(level: str = "INFO") -> None:
    """初始化根日志器（幂等，可重复调用）。

    统一走 stdout，避免 Windows 控制台编码问题；同时压制 uvicorn 默认的
    重复访问日志格式，让全部日志都具备 trace_id。
    """
    root = logging.getLogger()
    root.setLevel(level.upper())

    for handler in list(root.handlers):
        root.removeHandler(handler)

    # 统一以 UTF-8 输出 JSON 日志，避免 Windows 默认 GBK 编码写坏中文
    stream = sys.stdout
    reconfigure = getattr(stream, "reconfigure", None)
    if callable(reconfigure):
        try:
            reconfigure(encoding="utf-8", errors="replace")
        except (ValueError, OSError):  # pragma: no cover - 少数被重定向的流不支持
            pass
    handler = logging.StreamHandler(stream=stream)
    handler.setFormatter(JsonLogFormatter())
    root.addHandler(handler)

    # uvicorn 自带 handler 会导致同一行日志打印两次，这里统一交给 root
    for name in ("uvicorn", "uvicorn.error", "uvicorn.access"):
        logger = logging.getLogger(name)
        logger.handlers.clear()
        logger.propagate = True
    logging.getLogger("uvicorn.access").setLevel(logging.WARNING)
    # jieba 首次加载会输出大量 DEBUG 信息
    logging.getLogger("jieba").setLevel(logging.WARNING)


def log_event(
    logger: logging.Logger,
    event: str,
    *,
    level: int = logging.INFO,
    **fields: Any,
) -> None:
    """记录一条结构化事件日志。

    Args:
        logger: 目标 logger。
        event: 事件名，建议使用 ``领域.动作`` 形式，如 ``chat.completed``。
        level: 日志级别。
        **fields: 附加的结构化字段。
    """
    logger.log(level, event, extra={"extra_fields": {"event": event, **fields}})


class TraceIdMiddleware(BaseHTTPMiddleware):
    """为每个 HTTP 请求注入 trace_id，并记录访问日志与耗时。"""

    def __init__(self, app: Any, *, header_name: str = "X-Trace-Id") -> None:
        super().__init__(app)
        self.header_name = header_name
        self._logger = logging.getLogger("app.http")

    async def dispatch(self, request: Request, call_next: RequestResponseEndpoint) -> Response:
        trace_id = request.headers.get(self.header_name) or new_trace_id()
        token = set_trace_id(trace_id)
        started = time.perf_counter()
        status_code = 500
        try:
            response = await call_next(request)
            status_code = response.status_code
            response.headers[self.header_name] = trace_id
            return response
        except Exception:
            self._logger.exception(
                "http.unhandled_exception",
                extra={
                    "extra_fields": {
                        "event": "http.unhandled_exception",
                        "method": request.method,
                        "path": request.url.path,
                    }
                },
            )
            raise
        finally:
            elapsed_ms = round((time.perf_counter() - started) * 1000, 2)
            self._logger.info(
                "http.request",
                extra={
                    "extra_fields": {
                        "event": "http.request",
                        "method": request.method,
                        "path": request.url.path,
                        "status": status_code,
                        "latency_ms": elapsed_ms,
                    }
                },
            )
            reset_trace_id(token)
