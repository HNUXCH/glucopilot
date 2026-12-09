"""HTTP 契约：所有请求 / 响应的 Pydantic 模型。

命名约定
--------
* 对外 JSON 以产品接口文档为准：大部分接口使用 **snake_case**，
  少数列表型接口（RAG / 评测 / SSE 事件）按文档使用 **camelCase**；
* 内部 Python 字段一律 snake_case；需要输出 camelCase 的模型继承
  :class:`ApiModel`，由 ``alias_generator`` 自动转换；
* FastAPI 默认以别名（``by_alias=True``）序列化响应，因此无需在每个路由里手写。
"""

from __future__ import annotations

from datetime import datetime
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator
from pydantic.alias_generators import to_camel

# ---------------------------------------------------------------------------
# 模型基类
# ---------------------------------------------------------------------------


class ApiModel(BaseModel):
    """输出 camelCase、同时兼容 snake_case 入参的基类。"""

    model_config = ConfigDict(
        alias_generator=to_camel,
        populate_by_name=True,
        extra="ignore",
    )


class SnakeModel(BaseModel):
    """严格使用 snake_case 的模型（预测接口契约）。"""

    model_config = ConfigDict(extra="ignore")


# ---------------------------------------------------------------------------
# 通用
# ---------------------------------------------------------------------------

ChatRole = Literal["system", "user", "assistant", "tool"]


class ChatMessageIn(ApiModel):
    """对话历史中的一条消息。"""

    role: ChatRole = Field(description="消息角色")
    content: str = Field(default="", description="消息内容")


class ChatContext(ApiModel):
    """前端携带的患者上下文，用于个性化回答。"""

    nickname: str | None = Field(default=None, max_length=32, description="昵称")
    diabetes_type: str | None = Field(default=None, max_length=16, description="糖尿病分型，如 T2")
    target_low: float = Field(default=3.9, ge=2.0, le=6.0, description="目标血糖下限 mmol/L")
    target_high: float = Field(default=10.0, ge=6.0, le=20.0, description="目标血糖上限 mmol/L")

    @field_validator("diabetes_type")
    @classmethod
    def _normalize_type(cls, value: str | None) -> str | None:
        """分型统一大写，便于下游判断。"""
        return value.strip().upper() if value else value


class ChatRequest(ApiModel):
    """``POST /v1/chat/stream`` 请求体。"""

    session_id: str | None = Field(default=None, max_length=64, description="会话 ID，缺省自动生成")
    patient_id: int | None = Field(default=None, ge=1, description="患者 ID；为空则跳过档案类工具")
    message: str = Field(min_length=1, max_length=4000, description="用户本轮输入")
    history: list[ChatMessageIn] = Field(default_factory=list, max_length=40, description="历史对话")
    context: ChatContext = Field(default_factory=ChatContext, description="患者上下文")

    @field_validator("message")
    @classmethod
    def _strip_message(cls, value: str) -> str:
        """去除首尾空白并拒绝纯空白输入。"""
        value = value.strip()
        if not value:
            raise ValueError("message 不能为空")
        return value


class ErrorBody(SnakeModel):
    """统一错误响应体。"""

    code: str
    message: str
    trace_id: str | None = None


# ---------------------------------------------------------------------------
# 健康检查
# ---------------------------------------------------------------------------


class HealthResponse(SnakeModel):
    """``GET /health`` 响应。"""

    status: Literal["UP", "DEGRADED"]
    provider: str
    kb_chunks: int
    model_loaded: bool


# ---------------------------------------------------------------------------
# RAG
# ---------------------------------------------------------------------------


class RagSearchRequest(ApiModel):
    """``POST /v1/rag/search`` 请求体。"""

    query: str = Field(min_length=1, max_length=1000, description="检索问题")
    top_k: int = Field(default=5, ge=1, le=20, description="返回条数")

    @field_validator("query")
    @classmethod
    def _strip_query(cls, value: str) -> str:
        """去除首尾空白并拒绝纯空白查询。"""
        value = value.strip()
        if not value:
            raise ValueError("query 不能为空")
        return value


class RagHit(ApiModel):
    """单条检索命中（按文档聚合，snippet 为最相关段落）。"""

    doc_id: str
    title: str
    category: str
    score: float = Field(ge=0.0, description="RRF 融合分数")
    snippet: str


class KbDoc(ApiModel):
    """知识库文档概览。"""

    doc_id: str
    title: str
    category: str
    chunks: int


# ---------------------------------------------------------------------------
# 血糖预测
# ---------------------------------------------------------------------------


class GlucoseReading(SnakeModel):
    """一条血糖历史记录。"""

    ts: str = Field(description="测量时间，ISO8601，如 2025-03-01T08:00:00")
    value: float = Field(ge=0.1, le=50.0, description="血糖值 mmol/L")

    @field_validator("ts")
    @classmethod
    def _validate_ts(cls, value: str) -> str:
        """校验并规范化时间戳（输出不含时区的 ISO8601）。"""
        try:
            parsed = datetime.fromisoformat(value.strip())
        except ValueError as exc:
            raise ValueError(f"ts 不是合法的 ISO8601 时间: {value!r}") from exc
        return parsed.isoformat(timespec="seconds")


class PredictRequest(SnakeModel):
    """``POST /v1/predict/glucose`` 请求体。"""

    patient_id: int | None = Field(default=None, ge=1, description="患者 ID（仅用于日志/透传）")
    history: list[GlucoseReading] = Field(
        default_factory=list,
        max_length=2000,
        description="最近的血糖序列，建议按时间升序、间隔 15 分钟",
    )
    horizon_minutes: int = Field(default=120, ge=30, le=480, description="预测总时长")
    step_minutes: int = Field(default=30, ge=15, le=120, description="预测步长")
    target_low: float = Field(default=3.9, ge=2.0, le=6.0, description="低血糖判定阈值")
    target_high: float = Field(default=10.0, ge=6.0, le=20.0, description="高血糖判定阈值")

    @field_validator("history")
    @classmethod
    def _sort_history(cls, value: list[GlucoseReading]) -> list[GlucoseReading]:
        """按时间升序排序，容忍前端乱序提交。"""
        return sorted(value, key=lambda item: item.ts)

    @model_validator(mode="after")
    def _check_step(self) -> "PredictRequest":
        """步长必须小于等于总时长，否则无法产生预测点。"""
        if self.step_minutes > self.horizon_minutes:
            raise ValueError("step_minutes 不能大于 horizon_minutes")
        return self


class PredictPoint(SnakeModel):
    """单个预测点及其预测区间。"""

    ts: str
    value: float = Field(description="p50 预测值 mmol/L")
    lower: float = Field(description="p10 区间下界")
    upper: float = Field(description="p90 区间上界")


class PredictResponse(SnakeModel):
    """``POST /v1/predict/glucose`` 响应。"""

    model: str
    points: list[PredictPoint] = Field(default_factory=list)
    risk_of_hypo: float = Field(default=0.0, ge=0.0, le=1.0)
    risk_of_hyper: float = Field(default=0.0, ge=0.0, le=1.0)
    note: str | None = Field(default=None, description="数据不足等提示信息")


# ---------------------------------------------------------------------------
# 离线评测
# ---------------------------------------------------------------------------


class EvalRunRequest(ApiModel):
    """``POST /v1/eval/run`` 请求体（可选）。"""

    name: str = Field(default="glucose-golden-v1", max_length=64)
    top_k: int = Field(default=5, ge=1, le=20)
    limit: int | None = Field(default=None, ge=1, le=200, description="仅跑前 N 条，便于调试")
    include_cases: bool = Field(default=True, description="是否返回逐条明细")


class EvalCaseResult(ApiModel):
    """单条评测用例的结果。"""

    id: str
    query: str
    intent: str
    expected_intent: str | None = None
    difficulty: str = "medium"
    passed: bool
    recall_at_k: float = Field(ge=0.0, le=1.0)
    mrr: float = Field(default=0.0, ge=0.0, le=1.0)
    faithfulness: float = Field(ge=0.0, le=1.0)
    refusal_ok: bool
    tool_ok: bool
    expected_tool: str | None = None
    actual_tools: list[str] = Field(default_factory=list)
    retrieved_docs: list[str] = Field(default_factory=list)
    latency_ms: float
    failure_reason: str | None = None


class EvalRunResponse(ApiModel):
    """``POST /v1/eval/run`` 响应。"""

    name: str
    total: int
    passed: int
    recall_at_k: float
    mrr: float = 0.0
    faithfulness: float
    refusal_acc: float
    tool_accuracy: float
    duration_ms: float
    top_k: int = 5
    by_difficulty: dict[str, dict[str, float]] = Field(default_factory=dict)
    cases: list[EvalCaseResult] = Field(default_factory=list)


# ---------------------------------------------------------------------------
# SSE 事件负载（data 为单行 JSON）
# ---------------------------------------------------------------------------


class MetaPayload(ApiModel):
    """``event: meta``"""

    session_id: str
    message_id: str
    intent: str
    injection_detected: bool = False


class ToolPayload(ApiModel):
    """``event: tool``"""

    name: str
    arguments: dict[str, Any]
    result: Any
    latency_ms: float
    cached: bool = Field(default=False, description="是否命中会话内工具结果缓存")


class CitationPayload(ApiModel):
    """``event: citation``"""

    doc_id: str
    title: str
    score: float
    snippet: str


class DeltaPayload(ApiModel):
    """``event: delta``"""

    text: str


class ErrorPayload(ApiModel):
    """``event: error``"""

    code: str
    message: str


class DonePayload(ApiModel):
    """``event: done``"""

    prompt_tokens: int
    completion_tokens: int
    latency_ms: float
    provider: str
    model: str = ""
    finish_reason: Literal["stop", "length", "error", "fallback"] = "stop"
    degraded: bool = Field(default=False, description="真实 LLM 失败后是否回落到 mock")
    cache_hit: bool = Field(default=False, description="本轮是否命中语义缓存")
    cache_similarity: float | None = Field(default=None, description="命中时的相似度")


# ---------------------------------------------------------------------------
# 长会话摘要
# ---------------------------------------------------------------------------


class SummarizeMessage(ApiModel):
    """待摘要的一段对话消息。"""

    role: Literal["user", "assistant", "system"] = "user"
    content: str = ""


class SummarizeRequest(ApiModel):
    """``POST /v1/summarize`` 请求体。"""

    messages: list[SummarizeMessage] = Field(default_factory=list, max_length=200)
    max_chars: int = Field(default=400, ge=20, le=2000, description="摘要最大字数")


class SummarizeResponse(ApiModel):
    """``POST /v1/summarize`` 响应。"""

    summary: str
    provider: str


#: 所有 SSE 事件名
SSE_EVENTS: tuple[str, ...] = ("meta", "tool", "citation", "delta", "error", "done")
