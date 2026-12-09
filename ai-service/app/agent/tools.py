"""Agent 工具注册表与工具实现。

工具分两类：
* **业务数据类**：调用 Java 内部 Tool API（患者档案 / 血糖汇总 / 读数 / 告警 / 提醒）；
* **知识检索类**：复用本地 RAG 索引。

所有工具都遵循同一契约：参数校验失败或下游异常都返回 ``ok=False`` 的
:class:`ToolOutcome`，由编排层决定如何降级，绝不向上抛异常中断整条回答链路。
"""

from __future__ import annotations

import asyncio
import logging
import re
import time
from dataclasses import dataclass
from typing import Any, Awaitable, Callable

from app.agent.java_client import JavaToolError, JavaToolGateway
from app.llm.base import ToolObservation
from app.rag.retriever import Retriever

logger = logging.getLogger("app.agent.tools")

#: 工具处理函数签名
ToolHandler = Callable[["ToolContext", dict[str, Any]], Awaitable[Any]]

_TIME_RE = re.compile(r"^([01]\d|2[0-3]):[0-5]\d$")
_WEEKDAYS_RE = re.compile(r"^[1-7](?:,[1-7]){0,6}$")


@dataclass(slots=True)
class ToolContext:
    """工具执行上下文。"""

    java: JavaToolGateway
    retriever: Retriever
    patient_id: int | None = None


@dataclass(frozen=True, slots=True)
class ToolDefinition:
    """一个可被 LLM / 规则规划器调用的工具。"""

    name: str
    description: str
    parameters: dict[str, Any]
    handler: ToolHandler
    requires_patient: bool = False

    def to_openai_schema(self) -> dict[str, Any]:
        """转换为 OpenAI function-calling 的 JSON Schema。"""
        return {
            "type": "function",
            "function": {
                "name": self.name,
                "description": self.description,
                "parameters": self.parameters,
            },
        }


@dataclass(slots=True)
class ToolOutcome:
    """一次工具调用的结果（含耗时与错误信息）。"""

    name: str
    arguments: dict[str, Any]
    ok: bool
    data: Any = None
    error: str | None = None
    latency_ms: float = 0.0
    #: 是否直接命中会话内缓存（命中时不再请求 Java）
    cached: bool = False

    def to_observation(self) -> ToolObservation:
        """转换为 LLM 生成阶段使用的观测对象。"""
        return ToolObservation(
            name=self.name,
            ok=self.ok,
            arguments=self.arguments,
            data=self.data,
            error=self.error,
            latency_ms=self.latency_ms,
        )

    def to_sse_result(self) -> Any:
        """转换为 SSE ``tool`` 事件的 result 字段。"""
        if self.ok:
            return self.data
        return {"ok": False, "error": self.error, "degraded": True}


class ToolRegistry:
    """工具注册与执行器。"""

    def __init__(self, definitions: list[ToolDefinition] | None = None) -> None:
        self._tools: dict[str, ToolDefinition] = {}
        for definition in definitions or []:
            self.register(definition)

    def register(self, definition: ToolDefinition) -> None:
        """注册工具（重名覆盖并告警）。"""
        if definition.name in self._tools:
            logger.warning("工具 %s 被重复注册，后者覆盖前者", definition.name)
        self._tools[definition.name] = definition

    def get(self, name: str) -> ToolDefinition | None:
        """按名称获取工具定义。"""
        return self._tools.get(name)

    def __contains__(self, name: object) -> bool:
        return name in self._tools

    @property
    def names(self) -> list[str]:
        """全部工具名（保持注册顺序）。"""
        return list(self._tools)

    @property
    def requires_patient(self) -> set[str]:
        """需要 patient_id 的工具集合。"""
        return {name for name, tool in self._tools.items() if tool.requires_patient}

    def openai_tools(self) -> list[dict[str, Any]]:
        """全部工具的 OpenAI function-calling Schema。"""
        return [tool.to_openai_schema() for tool in self._tools.values()]

    async def execute(
        self,
        name: str,
        arguments: dict[str, Any] | None,
        ctx: ToolContext,
    ) -> ToolOutcome:
        """执行工具，任何异常都会被收敛为 ``ok=False``。"""
        started = time.perf_counter()
        args = arguments if isinstance(arguments, dict) else {}
        definition = self._tools.get(name)
        if definition is None:
            return ToolOutcome(
                name=name,
                arguments=args,
                ok=False,
                error=f"未注册的工具: {name}",
                latency_ms=_elapsed_ms(started),
            )
        if definition.requires_patient and not ctx.patient_id:
            return ToolOutcome(
                name=name,
                arguments=args,
                ok=False,
                error="缺少 patient_id，无法查询患者数据",
                latency_ms=_elapsed_ms(started),
            )

        try:
            data = await definition.handler(ctx, args)
            return ToolOutcome(
                name=name,
                arguments=args,
                ok=True,
                data=data,
                latency_ms=_elapsed_ms(started),
            )
        except (JavaToolError, ValueError) as exc:
            logger.warning("工具 %s 执行失败: %s", name, exc)
            return ToolOutcome(
                name=name,
                arguments=args,
                ok=False,
                error=str(exc),
                latency_ms=_elapsed_ms(started),
            )
        except Exception as exc:  # noqa: BLE001 - 工具失败不得影响主链路
            logger.exception("工具 %s 未预期异常", name)
            return ToolOutcome(
                name=name,
                arguments=args,
                ok=False,
                error=f"工具执行异常: {exc}",
                latency_ms=_elapsed_ms(started),
            )


# ---------------------------------------------------------------------------
# 工具实现
# ---------------------------------------------------------------------------


async def _get_patient_profile(ctx: ToolContext, args: dict[str, Any]) -> dict[str, Any]:
    """获取患者档案。"""
    assert ctx.patient_id is not None  # 由 requires_patient 保证
    return await ctx.java.get_patient_profile(ctx.patient_id)


async def _get_glucose_summary(ctx: ToolContext, args: dict[str, Any]) -> dict[str, Any]:
    """获取近 N 天血糖汇总。"""
    assert ctx.patient_id is not None
    days = _as_int(args, "days", default=7, minimum=1, maximum=90)
    return await ctx.java.get_glucose_summary(ctx.patient_id, days=days)


async def _get_recent_readings(ctx: ToolContext, args: dict[str, Any]) -> list[dict[str, Any]]:
    """获取最近血糖读数。"""
    assert ctx.patient_id is not None
    limit = _as_int(args, "limit", default=10, minimum=1, maximum=50)
    return await ctx.java.get_recent_readings(ctx.patient_id, limit=limit)


async def _get_recent_alerts(ctx: ToolContext, args: dict[str, Any]) -> list[dict[str, Any]]:
    """获取最近血糖告警。"""
    assert ctx.patient_id is not None
    limit = _as_int(args, "limit", default=5, minimum=1, maximum=20)
    return await ctx.java.get_recent_alerts(ctx.patient_id, limit=limit)


async def _create_glucose_reminder(ctx: ToolContext, args: dict[str, Any]) -> dict[str, Any]:
    """创建血糖监测提醒（写操作）。"""
    assert ctx.patient_id is not None
    label = _as_str(args, "label", default="血糖监测", max_length=40)
    remind_time = _as_str(args, "remind_time", default="07:00", max_length=5)
    weekdays = _as_str(args, "weekdays", default="1,2,3,4,5,6,7", max_length=13)
    if not _TIME_RE.match(remind_time):
        raise ValueError(f"remind_time 格式应为 HH:MM，收到 {remind_time!r}")
    if not _WEEKDAYS_RE.match(weekdays):
        raise ValueError(f"weekdays 格式应为 1-7 的逗号分隔，收到 {weekdays!r}")
    normalized_days = ",".join(sorted({item for item in weekdays.split(",")}, key=int))
    return await ctx.java.create_glucose_reminder(
        ctx.patient_id,
        label=label,
        remind_time=remind_time,
        weekdays=normalized_days,
    )


async def _search_medical_knowledge(ctx: ToolContext, args: dict[str, Any]) -> dict[str, Any]:
    """检索本地糖尿病知识库。"""
    query = _as_str(args, "query", default="", max_length=500)
    if not query:
        raise ValueError("query 不能为空")
    top_k = _as_int(args, "top_k", default=5, minimum=1, maximum=10)
    hits = await asyncio.to_thread(ctx.retriever.search, query, top_k)
    return {
        "count": len(hits),
        "hits": [
            {
                "doc_id": hit.doc_id,
                "title": hit.title,
                "category": hit.category,
                "score": hit.score,
                "snippet": hit.snippet,
            }
            for hit in hits
        ],
    }


def build_default_registry() -> ToolRegistry:
    """构建包含全部六个工具的注册表。"""
    registry = ToolRegistry()
    registry.register(
        ToolDefinition(
            name="get_patient_profile",
            description="获取当前患者的糖尿病档案（分型、目标血糖范围、身高体重、确诊时间）。无需参数。",
            parameters={"type": "object", "properties": {}, "required": []},
            handler=_get_patient_profile,
            requires_patient=True,
        )
    )
    registry.register(
        ToolDefinition(
            name="get_glucose_summary",
            description="获取患者近 N 天的血糖汇总统计（平均值、空腹/餐后均值、TIR/TBR/TAR、最高最低值）。",
            parameters={
                "type": "object",
                "properties": {
                    "days": {
                        "type": "integer",
                        "description": "统计天数，默认 7，范围 1-90",
                        "minimum": 1,
                        "maximum": 90,
                    }
                },
                "required": [],
            },
            handler=_get_glucose_summary,
            requires_patient=True,
        )
    )
    registry.register(
        ToolDefinition(
            name="get_recent_readings",
            description="获取患者最近的血糖测量记录（数值、测量时间、时段、分级）。",
            parameters={
                "type": "object",
                "properties": {
                    "limit": {
                        "type": "integer",
                        "description": "返回条数，默认 10，范围 1-50",
                        "minimum": 1,
                        "maximum": 50,
                    }
                },
                "required": [],
            },
            handler=_get_recent_readings,
            requires_patient=True,
        )
    )
    registry.register(
        ToolDefinition(
            name="get_recent_alerts",
            description="获取患者最近的血糖告警记录（告警类型、严重程度、标题、触发值、时间）。",
            parameters={
                "type": "object",
                "properties": {
                    "limit": {
                        "type": "integer",
                        "description": "返回条数，默认 5，范围 1-20",
                        "minimum": 1,
                        "maximum": 20,
                    }
                },
                "required": [],
            },
            handler=_get_recent_alerts,
            requires_patient=True,
        )
    )
    registry.register(
        ToolDefinition(
            name="create_glucose_reminder",
            description="为患者创建周期性血糖监测提醒。仅在用户明确要求设置提醒时调用。",
            parameters={
                "type": "object",
                "properties": {
                    "label": {"type": "string", "description": "提醒名称，如“空腹血糖”"},
                    "remind_time": {
                        "type": "string",
                        "description": "提醒时间，24 小时制 HH:MM，如 07:00",
                        "pattern": "^([01]\\d|2[0-3]):[0-5]\\d$",
                    },
                    "weekdays": {
                        "type": "string",
                        "description": "重复的星期，逗号分隔，1=周一 … 7=周日，如 1,2,3,4,5",
                    },
                },
                "required": ["label", "remind_time", "weekdays"],
            },
            handler=_create_glucose_reminder,
            requires_patient=True,
        )
    )
    registry.register(
        ToolDefinition(
            name="search_medical_knowledge",
            description="检索本地糖尿病医学知识库，返回相关文档片段，用于回答饮食、运动、用药、监测等问题。",
            parameters={
                "type": "object",
                "properties": {
                    "query": {"type": "string", "description": "检索问题"},
                    "top_k": {
                        "type": "integer",
                        "description": "返回条数，默认 5，范围 1-10",
                        "minimum": 1,
                        "maximum": 10,
                    },
                },
                "required": ["query"],
            },
            handler=_search_medical_knowledge,
            requires_patient=False,
        )
    )
    return registry


def _as_int(args: dict[str, Any], key: str, *, default: int, minimum: int, maximum: int) -> int:
    """从工具参数中安全读取整数并夹紧到区间。"""
    raw = args.get(key, default)
    try:
        value = int(raw)
    except (TypeError, ValueError):
        value = default
    return max(minimum, min(maximum, value))


def _as_str(args: dict[str, Any], key: str, *, default: str, max_length: int) -> str:
    """从工具参数中安全读取字符串并裁剪长度。"""
    raw = args.get(key, default)
    if raw is None:
        return default
    return str(raw).strip()[:max_length] or default


def _elapsed_ms(started: float) -> float:
    """计算耗时（毫秒，保留两位小数）。"""
    return round((time.perf_counter() - started) * 1000, 2)
