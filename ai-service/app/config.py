"""服务配置：基于 pydantic-settings 从环境变量 / `.env` 读取。

设计要点
--------
1. **单一配置源**：所有可调参数集中在此，避免散落的 ``os.getenv``。
2. **默认即连真实模型**：``LLM_PROVIDER`` 默认 ``deepseek``，缺 Key 直接启动失败；
   哈希向量 + 本地训练模型的方式完整运行，不访问外网。
3. **失败不阻塞启动**：缺少 LLM Key 等"软配置"只在运行时降级，不在导入期抛错。
"""

from __future__ import annotations

import os
from functools import lru_cache
from pathlib import Path
from typing import Literal

from pydantic import Field, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

#: 服务根目录（``ai-service/``），用于定位知识库、缓存等相对路径
SERVICE_ROOT: Path = Path(__file__).resolve().parent.parent

LLMProviderName = Literal["stub", "deepseek", "openai_compat"]
EmbeddingProviderName = Literal["hash_tfidf", "openai_compat"]

#: 不同 LLM 厂商的默认接入参数
_DEFAULT_LLM_BASE_URL: dict[str, str] = {
    "deepseek": "https://api.deepseek.com/v1",
    "openai_compat": "",
}
_DEFAULT_LLM_MODEL: dict[str, str] = {
    "deepseek": "deepseek-chat",
    "openai_compat": "",
}


class Settings(BaseSettings):
    """服务全部配置项。

    环境变量名与字段名大小写不敏感地一一对应，例如 ``llm_provider``
    对应 ``LLM_PROVIDER``。列表型配置使用英文逗号分隔。
    """

    model_config = SettingsConfigDict(
        env_file=SERVICE_ROOT / ".env",
        env_file_encoding="utf-8",
        extra="ignore",
        case_sensitive=False,
    )

    # ---------------- 服务基础信息 ----------------
    app_name: str = "GlucoPilot AI Service"
    app_version: str = "1.0.0"
    app_env: str = "dev"
    log_level: str = "INFO"
    cors_origins: str = "http://127.0.0.1:8080,http://localhost:8080,http://localhost:5173"

    # ---------------- LLM ----------------
    llm_provider: LLMProviderName = "deepseek"
    llm_base_url: str = ""
    llm_api_key: str = ""
    llm_model: str = ""
    # 厂商惯用命名：允许直接把 DEEPSEEK_API_KEY / OPENAI_API_KEY 写进 .env，
    # 不必改名为 LLM_API_KEY（pydantic 读取 .env 不会注入 os.environ，
    # 所以必须在 Settings 里声明成字段才能读到）。
    deepseek_api_key: str = ""
    openai_api_key: str = ""
    llm_temperature: float = Field(default=0.3, ge=0.0, le=2.0)
    llm_max_tokens: int = Field(default=900, ge=64, le=8192)
    llm_timeout_seconds: float = Field(default=30.0, gt=1.0, le=300.0)
    llm_stream_usage: bool = True
    agent_llm_planning: bool = True
    #: 一次对话最多执行几个工具（防止 LLM 规划出过多调用）
    agent_max_tools: int = Field(default=4, ge=1, le=8)
    #: LLM 规划的超时；超时直接回落规则规划，不让规划拖慢首字
    agent_planning_timeout_seconds: float = Field(default=2.0, gt=0.2, le=10.0)
    #: 工具结果会话内复用（同一会话 60 秒内重复查询不再打 Java）
    tool_cache_enabled: bool = True
    tool_cache_ttl_seconds: int = Field(default=60, ge=1)

    # ---------------- Embedding ----------------
    embedding_provider: EmbeddingProviderName = "hash_tfidf"
    embedding_base_url: str = ""
    embedding_api_key: str = ""
    embedding_model: str = "text-embedding-3-small"
    embedding_dim: int = Field(default=512, ge=64, le=4096)
    embedding_timeout_seconds: float = Field(default=15.0, gt=1.0, le=120.0)

    # ---------------- RAG ----------------
    rag_top_k: int = Field(default=5, ge=1, le=20)
    rag_candidate_k: int = Field(default=30, ge=5, le=200)
    rag_rrf_k: int = Field(default=60, ge=1, le=1000)

    # ---------------- 语义缓存 ----------------
    # 只缓存「不调用业务工具」的知识类回答：带患者数据的回答会随时间变化，
    # 缓存它等于给出过期建议，这是硬约束，不是可调参数。
    semantic_cache_enabled: bool = True
    # 相似度阈值。实测数据（hash_tfidf）：同义改写 0.78~0.85，无关问题 0.46~0.66，
    # 所以 0.80 是有区分度的位置。接入真实 embedding 后向量空间更稠密，可上调到 0.90+。
    semantic_cache_threshold: float = Field(default=0.80, ge=0.5, le=0.999)
    semantic_cache_ttl_seconds: int = Field(default=86400, ge=60)
    semantic_cache_max_entries: int = Field(default=512, ge=8)
    # 太短的回答（拒答文案、报错）没有复用价值
    semantic_cache_min_answer_chars: int = Field(default=40, ge=0)
    rag_min_score: float = Field(default=0.0, ge=0.0, le=1.0)

    # ---------------- Java 业务中台 ----------------
    java_base_url: str = "http://127.0.0.1:8080"
    internal_token: str = "dev-only-internal-token-change-me"
    java_timeout_seconds: float = Field(default=3.0, gt=0.5, le=30.0)

    # ---------------- 血糖预测 ----------------
    forecast_enabled: bool = True
    forecast_train_patients: int = Field(default=200, ge=10, le=500)
    forecast_train_days: int = Field(default=90, ge=10, le=180)
    forecast_sample_stride: int = Field(default=16, ge=2, le=96)
    forecast_max_train_rows: int = Field(default=120_000, ge=5_000, le=500_000)
    forecast_time_budget_seconds: float = Field(default=55.0, gt=5.0, le=300.0)

    # ---------------- 路径 ----------------
    knowledge_dir: Path = SERVICE_ROOT / "app" / "knowledge"
    cache_dir: Path = SERVICE_ROOT / ".cache"

    # ---------------- 派生属性 ----------------
    @property
    def service_root(self) -> Path:
        """服务根目录。"""
        return SERVICE_ROOT

    @property
    def cors_origin_list(self) -> list[str]:
        """把逗号分隔的 CORS 配置解析为列表。"""
        return [item.strip() for item in self.cors_origins.split(",") if item.strip()]

    @property
    def model_cache_path(self) -> Path:
        """预测模型的磁盘缓存路径。"""
        return self.cache_dir / "glucose_model.joblib"

    @property
    def effective_llm_base_url(self) -> str:
        """当前 Provider 实际使用的 Base URL（自动补全厂商默认值）。"""
        base = (self.llm_base_url or _DEFAULT_LLM_BASE_URL.get(self.llm_provider, "")).strip()
        return base.rstrip("/")

    @property
    def effective_llm_model(self) -> str:
        """当前 Provider 实际使用的模型名。"""
        return (self.llm_model or _DEFAULT_LLM_MODEL.get(self.llm_provider, "")).strip()

    @property
    def effective_llm_api_key(self) -> str:
        """LLM API Key，兼容厂商惯用环境变量名。

        优先级：``LLM_API_KEY`` > ``DEEPSEEK_API_KEY`` / ``OPENAI_API_KEY`` > 进程环境变量。
        """
        if (self.llm_api_key or "").strip():
            return self.llm_api_key.strip()

        vendor_key = {
            "deepseek": self.deepseek_api_key,
            "openai_compat": self.openai_api_key,
        }.get(self.llm_provider, "")
        if (vendor_key or "").strip():
            return vendor_key.strip()

        fallback_name = {
            "deepseek": "DEEPSEEK_API_KEY",
            "openai_compat": "OPENAI_API_KEY",
        }.get(self.llm_provider)
        return (os.getenv(fallback_name, "") if fallback_name else "").strip()

    @property
    def is_test_env(self) -> bool:
        """测试环境判定：只有这里允许使用离线桩。"""
        return self.app_env.strip().lower() in {"test", "ci"}

    @property
    def llm_configured(self) -> bool:
        """真实 LLM 是否具备可用配置；缺失时服务拒绝启动。"""
        return bool(
            self.effective_llm_api_key
            and self.effective_llm_base_url
            and self.effective_llm_model
        )

    @property
    def effective_embedding_api_key(self) -> str:
        """Embedding API Key，兼容 ``OPENAI_API_KEY``。"""
        if self.embedding_api_key:
            return self.embedding_api_key.strip()
        return os.getenv("OPENAI_API_KEY", "").strip()

    @property
    def embedding_configured(self) -> bool:
        """真实 Embedding 是否具备可用配置。"""
        return bool(
            self.embedding_provider == "openai_compat"
            and (self.embedding_base_url or self.effective_llm_base_url)
            and self.effective_embedding_api_key
        )

    @property
    def effective_embedding_base_url(self) -> str:
        """Embedding 服务地址，缺省时复用 LLM 的 Base URL。"""
        return (self.embedding_base_url or self.effective_llm_base_url).rstrip("/")

    @field_validator("llm_provider", "embedding_provider", mode="before")
    @classmethod
    def _normalize_provider(cls, value: object) -> object:
        """Provider 名称统一小写，容忍 ``DeepSeek`` 之类写法。"""
        return value.strip().lower() if isinstance(value, str) else value

    @field_validator("log_level", mode="before")
    @classmethod
    def _normalize_log_level(cls, value: object) -> object:
        """日志级别统一大写。"""
        return value.strip().upper() if isinstance(value, str) else value

    def ensure_directories(self) -> None:
        """确保运行期需要的目录存在（缓存、模型）。"""
        self.cache_dir.mkdir(parents=True, exist_ok=True)


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    """返回进程级单例配置（便于测试时通过 ``clear_cache`` 重置）。"""
    settings = Settings()
    settings.ensure_directories()
    return settings
