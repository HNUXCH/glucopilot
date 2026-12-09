"""LLM Provider 工厂。

运行时不接受 ``stub``：真实模型之外没有第二条生成路径。
``offline_stub`` 只允许在 ``APP_ENV=test`` 下创建，供单元测试使用；
缺 Key 或初始化失败都**直接抛错**，把问题暴露在启动阶段而不是线上。
"""

from __future__ import annotations

import logging

from app.config import Settings
from app.llm.base import LLMProvider
from app.llm.offline import OfflineStubProvider
from app.llm.openai_compat import OpenAICompatProvider

logger = logging.getLogger("app.llm.factory")

#: 测试专用 provider 名
STUB_PROVIDER = "stub"


def create_provider(settings: Settings) -> LLMProvider:
    """按配置创建 LLM Provider。

    Raises:
        RuntimeError: 配置为 stub 但不在测试环境，或缺少必需的模型配置。
    """
    if settings.llm_provider == STUB_PROVIDER:
        if not settings.is_test_env:
            raise RuntimeError(
                "LLM_PROVIDER=stub 只允许在测试环境使用（APP_ENV=test）。"
                "运行时不提供离线回答，请配置真实模型。"
            )
        logger.warning("LLM Provider = stub（测试环境，不访问外网）")
        return OfflineStubProvider()

    if not settings.llm_configured:
        raise RuntimeError(
            f"LLM_PROVIDER={settings.llm_provider} 缺少 base_url / model / api_key，"
            "服务拒绝启动。请在 ai-service/.env 中配置真实模型。"
        )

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

    logger.info(
        "LLM Provider = %s（model=%s, base_url=%s）",
        provider.name,
        provider.model,
        settings.effective_llm_base_url,
    )
    return provider
