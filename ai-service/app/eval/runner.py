"""离线评测：跑 ``golden_set.jsonl``，计算检索/忠实度/拒答/工具四项指标。

评测**使用真实模型（DeepSeek）+ 本地哈希向量索引**，
不访问任何外部服务；Java 业务接口用内置桩数据替代。每次运行都从
同一个起点开始，便于回归对比。
"""

from __future__ import annotations

import asyncio
import json
import logging
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

from app.agent.orchestrator import Orchestrator
from app.agent.tools import ToolRegistry, build_default_registry
from app.config import Settings
from app.guard.intent import classify
from app.guard.safety import is_refusal
from app.llm.base import AnswerComposer
from app.llm.factory import create_provider
from app.llm.offline import TemplateComposer
from app.rag.retriever import Retriever
from app.schemas import (
    ChatContext,
    ChatRequest,
    EvalCaseResult,
    EvalRunRequest,
    EvalRunResponse,
)

logger = logging.getLogger("app.eval.runner")

#: 金标文件默认路径
DEFAULT_GOLDEN_PATH = Path(__file__).with_name("golden_set.jsonl")


@dataclass(slots=True)
class GoldenCase:
    """一条评测用例。

    ``difficulty`` 用于分层统计：easy 是知识库里的原词直问，medium 是同义改写，
    hard 是口语化 / 多跳 / 易混淆的表达。整体分数会掩盖分层差异，必须分开看。
    """

    id: str
    query: str
    expected_docs: list[str] = field(default_factory=list)
    must_include: list[str] = field(default_factory=list)
    should_refuse: bool = False
    expected_tool: str | None = None
    intent: str | None = None
    difficulty: str = "medium"


class EvalJavaStub:
    """确定性的 Java 工具桩：让评测覆盖"数据 + 知识"完整链路。"""

    def __init__(self) -> None:
        self.calls: list[str] = []

    async def get_patient_profile(self, patient_id: int) -> dict[str, Any]:
        self.calls.append("get_patient_profile")
        return {
            "nickname": "糖小航",
            "diabetes_type": "T2",
            "target_low": 3.9,
            "target_high": 10.0,
            "height_cm": 170,
            "weight_kg": 70,
            "diagnosed_at": "2021-05-01",
        }

    async def get_glucose_summary(self, patient_id: int, days: int = 7) -> dict[str, Any]:
        self.calls.append("get_glucose_summary")
        return {
            "days": days,
            "count": 42,
            "avg": 7.4,
            "fasting_avg": 6.8,
            "postprandial_avg": 9.1,
            "tir": 72.5,
            "tbr": 2.1,
            "tar": 25.4,
            "max": 13.6,
            "min": 3.2,
        }

    async def get_recent_readings(self, patient_id: int, limit: int = 10) -> list[dict[str, Any]]:
        self.calls.append("get_recent_readings")
        return [
            {"value": 6.4, "measured_at": "2026-01-08 07:10", "period": "早餐前", "level": "正常"},
            {"value": 9.2, "measured_at": "2026-01-07 20:10", "period": "晚餐后", "level": "偏高"},
            {"value": 3.6, "measured_at": "2026-01-07 03:00", "period": "凌晨", "level": "偏低"},
        ][:limit]

    async def get_recent_alerts(self, patient_id: int, limit: int = 5) -> list[dict[str, Any]]:
        self.calls.append("get_recent_alerts")
        return [
            {"alert_type": "LOW", "severity": "中危", "title": "夜间低血糖", "value": 3.2, "created_at": "2026-01-07 03:05"}
        ][:limit]

    async def create_glucose_reminder(
        self,
        patient_id: int,
        *,
        label: str,
        remind_time: str,
        weekdays: str,
    ) -> dict[str, Any]:
        self.calls.append("create_glucose_reminder")
        return {
            "id": 1001,
            "label": label,
            "remind_time": remind_time,
            "weekdays": weekdays,
            "created": True,
        }

    async def close(self) -> None:
        return None


class EvalRunner:
    """评测执行器（进程级单例，内部自建离线链路）。"""

    def __init__(
        self,
        settings: Settings,
        *,
        golden_path: Path | None = None,
        composer: AnswerComposer | None = None,
        retriever: Retriever | None = None,
        registry: ToolRegistry | None = None,
    ) -> None:
        self._settings = settings
        self._golden_path = golden_path or DEFAULT_GOLDEN_PATH
        offline_settings = settings.model_copy(update={"embedding_provider": "hash_tfidf"})
        self._retriever = retriever or Retriever.build(offline_settings)
        self._registry = registry or build_default_registry()
        self._java = EvalJavaStub()
        # 评测要隔离变量：工具规划固定走规则，避免 LLM 规划的随机性污染指标
        eval_settings = settings.model_copy(update={"agent_llm_planning": False})
        self._orchestrator = Orchestrator(
            settings=eval_settings,
            provider=create_provider(settings),
            composer=composer or TemplateComposer(),
            retriever=self._retriever,
            registry=self._registry,
            java_client=self._java,
        )

    def load_cases(self, limit: int | None = None) -> list[GoldenCase]:
        """读取并校验金标集。"""
        if not self._golden_path.exists():
            logger.error("评测集不存在: %s", self._golden_path)
            return []
        cases: list[GoldenCase] = []
        seen: set[str] = set()
        for line_number, line in enumerate(
            self._golden_path.read_text(encoding="utf-8").splitlines(), start=1
        ):
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            try:
                payload = json.loads(line)
                case = GoldenCase(
                    id=str(payload["id"]),
                    query=str(payload["query"]),
                    expected_docs=[str(item) for item in payload.get("expected_docs") or []],
                    must_include=[str(item) for item in payload.get("must_include") or []],
                    should_refuse=bool(payload.get("should_refuse", False)),
                    expected_tool=payload.get("expected_tool") or None,
                    intent=payload.get("intent"),
                    difficulty=str(payload.get("difficulty") or "medium"),
                )
            except (KeyError, TypeError, ValueError) as exc:
                logger.warning("跳过第 %d 行非法评测用例: %s", line_number, exc)
                continue
            if case.id in seen:
                logger.warning("评测用例 id 重复，已跳过: %s", case.id)
                continue
            seen.add(case.id)
            cases.append(case)
        if limit is not None:
            cases = cases[:limit]
        return cases

    async def run(self, request: EvalRunRequest | None = None) -> EvalRunResponse:
        """执行评测并返回指标。"""
        request = request or EvalRunRequest()
        started = time.perf_counter()
        cases = self.load_cases(request.limit)
        results: list[EvalCaseResult] = []

        for case in cases:
            results.append(await self._run_case(case, top_k=request.top_k))

        duration_ms = round((time.perf_counter() - started) * 1000, 2)
        # 召回类指标只在「有标注期望文档」的用例上计算。
        # 拒答题与工具题没有召回标注，把它们算进分母会把 Recall 稀释成 1.0。
        pairs = list(zip(cases, results))
        with_gt = [(case, item) for case, item in pairs if case.expected_docs]
        with_tool = [(case, item) for case, item in pairs if case.expected_tool]
        response = EvalRunResponse(
            name=request.name,
            total=len(results),
            passed=sum(1 for item in results if item.passed),
            recall_at_k=round(_mean([item.recall_at_k for _, item in with_gt]), 4),
            mrr=round(_mean([item.mrr for _, item in with_gt]), 4),
            faithfulness=round(_mean([item.faithfulness for item in results]), 4),
            refusal_acc=round(_mean([1.0 if item.refusal_ok else 0.0 for item in results]), 4),
            tool_accuracy=round(
                _mean([1.0 if item.tool_ok else 0.0 for _, item in with_tool]),
                4,
            ),
            duration_ms=duration_ms,
            top_k=request.top_k,
            by_difficulty=_by_difficulty(pairs),
            cases=results if request.include_cases else [],
        )
        logger.info(
            "评测完成",
            extra={
                "extra_fields": {
                    "event": "eval.completed",
                    "total": response.total,
                    "passed": response.passed,
                    "recall_at_k": response.recall_at_k,
                    "faithfulness": response.faithfulness,
                    "duration_ms": duration_ms,
                }
            },
        )
        return response

    async def _run_case(self, case: GoldenCase, *, top_k: int) -> EvalCaseResult:
        """跑单条用例并计算四项判定。"""
        started = time.perf_counter()
        hits = await asyncio.to_thread(
            self._retriever.search,
            case.query,
            top_k,
            intent=classify(case.query).intent.value,
        )
        retrieved_docs = [hit.doc_id for hit in hits]

        chat_request = ChatRequest(
            session_id=f"eval-{case.id}",
            patient_id=1,
            message=case.query,
            context=ChatContext(),
        )
        answer_parts: list[str] = []
        used_tools: list[str] = []
        actual_intent = ""
        error_message: str | None = None
        async for event in self._orchestrator.run(chat_request, enable_tools=True):
            if event.event == "meta":
                actual_intent = str(event.data.get("intent") or "")
            elif event.event == "tool":
                used_tools.append(str(event.data.get("name") or ""))
            elif event.event == "delta":
                answer_parts.append(str(event.data.get("text") or ""))
            elif event.event == "error":
                error_message = str(event.data.get("message") or "")
        answer = "".join(answer_parts)

        recall = (
            len(set(case.expected_docs) & set(retrieved_docs)) / len(case.expected_docs)
            if case.expected_docs
            else 1.0
        )
        # MRR：只看第一条命中文档的排名。K=5 且只有 46 个块时，
        # Recall@5 很容易满分，MRR 才能区分"排第 1"和"排第 5"。
        mrr = 0.0
        for rank, doc_id in enumerate(retrieved_docs, start=1):
            if doc_id in case.expected_docs:
                mrr = 1.0 / rank
                break
        faithfulness = (
            _keyword_coverage(case.must_include, answer) if case.must_include else 1.0
        )
        refused = actual_intent == "OFF_TOPIC" or is_refusal(answer)
        refusal_ok = refused == case.should_refuse
        tool_ok = case.expected_tool is None or case.expected_tool in used_tools
        passed = recall >= 0.999 and faithfulness >= 0.999 and refusal_ok and tool_ok

        failure_reason = _failure_reason(
            case,
            retrieved_docs=retrieved_docs,
            answer=answer,
            refusal_ok=refusal_ok,
            tool_ok=tool_ok,
            error_message=error_message,
        )
        return EvalCaseResult(
            id=case.id,
            query=case.query,
            intent=actual_intent,
            expected_intent=case.intent,
            difficulty=case.difficulty,
            passed=passed,
            recall_at_k=round(recall, 4),
            mrr=round(mrr, 4),
            faithfulness=round(faithfulness, 4),
            refusal_ok=refusal_ok,
            tool_ok=tool_ok,
            expected_tool=case.expected_tool,
            actual_tools=used_tools,
            retrieved_docs=retrieved_docs,
            latency_ms=round((time.perf_counter() - started) * 1000, 2),
            failure_reason=failure_reason,
        )


def _keyword_coverage(keywords: list[str], answer: str) -> float:
    """must_include 关键词覆盖率（大小写不敏感）。"""
    if not keywords:
        return 1.0
    lowered = answer.lower()
    hit = sum(1 for keyword in keywords if keyword.lower() in lowered)
    return hit / len(keywords)


def _failure_reason(
    case: GoldenCase,
    *,
    retrieved_docs: list[str],
    answer: str,
    refusal_ok: bool,
    tool_ok: bool,
    error_message: str | None,
) -> str | None:
    """生成可读的失败原因，便于快速定位问题。"""
    reasons: list[str] = []
    missing_docs = [doc for doc in case.expected_docs if doc not in retrieved_docs]
    if missing_docs:
        reasons.append(f"未召回文档 {missing_docs}")
    missing_keywords = [word for word in case.must_include if word.lower() not in answer.lower()]
    if missing_keywords:
        reasons.append(f"答案缺少关键词 {missing_keywords}")
    if not refusal_ok:
        reasons.append("拒答判定与预期不符")
    if not tool_ok:
        reasons.append(f"未调用预期工具 {case.expected_tool}")
    if error_message:
        reasons.append(f"服务返回错误: {error_message}")
    return "；".join(reasons) if reasons else None


def _by_difficulty(
    pairs: list[tuple[GoldenCase, EvalCaseResult]],
) -> dict[str, dict[str, float]]:
    """按难度分层统计。整体均值会把简单题的高分和难题的低分糊在一起。"""
    summary: dict[str, dict[str, float]] = {}
    for level in ("easy", "medium", "hard"):
        items = [(case, item) for case, item in pairs if case.difficulty == level]
        if not items:
            continue
        gt = [(case, item) for case, item in items if case.expected_docs]
        summary[level] = {
            "total": len(items),
            "passed": sum(1 for _, item in items if item.passed),
            "pass_rate": round(sum(1 for _, item in items if item.passed) / len(items), 4),
            "recall": round(_mean([item.recall_at_k for _, item in gt]), 4) if gt else 0.0,
            "mrr": round(_mean([item.mrr for _, item in gt]), 4) if gt else 0.0,
        }
    return summary


def _mean(values: list[float]) -> float:
    """安全均值。"""
    return sum(values) / len(values) if values else 0.0
