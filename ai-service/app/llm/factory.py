"""LLM Provider 工厂。

根据 ``LLM_PROVIDER`` 与配置完整度选择实现；任何配置缺失或构造失败都
回落到 :class:`~app.llm.mock.MockProvider`，保证服务永远可用。
"""

from __future__ import annotations

import logging

from app.config import Settings
from app.llm.base import LLMProvider
from app.llm.mock import MockProvider
from app.llm.openai_compat import OpenAICompatProvider

logger = logging.getLogger("app.llm.factory")


def create_provider(settings: Settings) -> LLMProvider:
    """按配置创建 LLM Provider。

    Args:
        settings: 服务配置。

    Returns:
        可用的 Provider 实例（mock 或 OpenAI 兼容实现）。
    """
    if settings.llm_provider == "mock":
        logger.info("LLM Provider = mock（离线模式，不访问外网）")
        return MockProvider()

    if not settings.llm_configured:
        logger.warning(
            "LLM_PROVIDER=%s 但缺少 base_url / model / api_key，已回落到 mock",
            settings.llm_provider,
        )
        return MockProvider()

    try:
        provider = OpenAICompatProvider(
            provider_name=settings.llm_provider,
            base_url=settings.effective_llm_base_url,
            api_key=settings.effective_llm_api_key,
            model=settings.effective_llm_model,
            timeout_seconds=settings.llm_timeout_seconds,
            default_temperature=settings.llm_temperature,
            default_max_tokens=settings.llm_max_tokens,
            include_usage=settings.llm_stream_usage,
        )
    except Exception as exc:  # noqa: BLE001 - 构造失败也不应阻塞启动
        logger.warning("LLM Provider 初始化失败，已回落到 mock: %s", exc)
        return MockProvider()

    logger.info(
        "LLM Provider = %s（model=%s, base_url=%s）",
        provider.name,
        provider.model,
        settings.effective_llm_base_url,
    )
    return provider
