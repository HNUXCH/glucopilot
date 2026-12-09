"""LLM 抽象层：Provider、消息结构与离线模板生成器。"""

from app.llm.base import (
    AnswerComposer,
    AnswerContext,
    ChatChunk,
    ChatMessage,
    ChatResult,
    Citation,
    LLMError,
    LLMProvider,
    ToolCall,
    ToolObservation,
    Usage,
    estimate_tokens,
)
from app.llm.factory import create_provider
from app.llm.offline import OfflineStubProvider, TemplateComposer
from app.llm.openai_compat import OpenAICompatProvider

__all__ = [
    "AnswerComposer",
    "AnswerContext",
    "ChatChunk",
    "ChatMessage",
    "ChatResult",
    "Citation",
    "LLMError",
    "LLMProvider",
    "OfflineStubProvider",
    "OpenAICompatProvider",
    "TemplateComposer",
    "ToolCall",
    "ToolObservation",
    "Usage",
    "create_provider",
    "estimate_tokens",
]
