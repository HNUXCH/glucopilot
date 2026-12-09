"""FastAPI 应用入口：路由注册、生命周期、统一错误处理。

启动流程（lifespan）
--------------------
1. 初始化结构化日志；
2. 构建 RAG 索引（切块 → 向量化 → 混合索引）；
3. 加载 / 首次训练血糖预测模型（写入 ``.cache``）；
4. 创建 LLM Provider、Java 工具客户端、Agent 编排器、评测器；
5. 应用关闭时释放 HTTP 连接池。

以上任一步骤失败都不会阻止服务启动：RAG 退化为 BM25-only、模型退化为
持续性预测、LLM 失败时回落本地规则，``/health`` 会如实反映状态。
"""

from __future__ import annotations

import asyncio
import json
import logging
import time
from contextlib import asynccontextmanager
from dataclasses import dataclass
from datetime import datetime
from typing import Any, AsyncIterator

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse, StreamingResponse

from app.agent.java_client import JavaToolClient
from app.agent.tool_cache import ToolResultCache
from app.agent.orchestrator import Orchestrator
from app.agent.tools import ToolRegistry, build_default_registry
from app.cache.semantic import SemanticCache
from app.config import Settings, get_settings
from app.eval.runner import EvalRunner
from app.forecast.registry import ModelRegistry
from app.guard.intent import classify
from app.llm.base import AnswerComposer, LLMProvider
from app.llm.factory import create_provider
from app.llm.offline import TemplateComposer
from app.observability import (
    TraceIdMiddleware,
    configure_logging,
    get_trace_id,
    log_event,
    new_trace_id,
    reset_trace_id,
    set_trace_id,
)
from app.rag.retriever import Retriever
from app.schemas import (
    ChatRequest,
    ErrorBody,
    EvalRunRequest,
    EvalRunResponse,
    HealthResponse,
    KbDoc,
    PredictRequest,
    PredictResponse,
    RagHit,
    RagSearchRequest,
    SummarizeRequest,
    SummarizeResponse,
)
from app.summarizer import SummarizationService

logger = logging.getLogger("app.main")

#: SSE 响应头：禁用缓存与反向代理缓冲
_SSE_HEADERS = {
    "Cache-Control": "no-cache, no-transform",
    "Connection": "keep-alive",
    "X-Accel-Buffering": "no",
}


@dataclass(slots=True)
class ServiceContainer:
    """进程级依赖容器（挂在 ``app.state.container``）。"""

    settings: Settings
    provider: LLMProvider
    composer: AnswerComposer
    retriever: Retriever
    tool_registry: ToolRegistry
    java_client: JavaToolClient
    orchestrator: Orchestrator
    cache: SemanticCache
    tool_cache: ToolResultCache
    model_registry: ModelRegistry
    summarizer: SummarizationService
    eval_runner: EvalRunner
    started_at: float


def format_sse(event: str, data: dict[str, Any]) -> str:
    """把事件序列化为 SSE 帧（data 为单行 JSON）。"""
    payload = json.dumps(data, ensure_ascii=False, separators=(",", ":"), default=str)
    return f"event: {event}\ndata: {payload}\n\n"


def _sse_error(message: str, code: str = "internal_error") -> str:
    """构造兜底错误帧。"""
    return format_sse(
        "error",
        ErrorBody(code=code, message=message, trace_id=get_trace_id()).model_dump(),
    )


@asynccontextmanager
async def lifespan(application: FastAPI) -> AsyncIterator[None]:
    """应用启动 / 关闭钩子。"""
    settings = get_settings()
    configure_logging(settings.log_level)
    started_at = time.perf_counter()
    log_event(
        logger,
        "service.starting",
        version=settings.app_version,
        env=settings.app_env,
        provider=settings.llm_provider,
        embedding=settings.embedding_provider,
    )

    settings.ensure_directories()
    provider = create_provider(settings)
    composer = TemplateComposer()

    try:
        retriever = await asyncio.to_thread(Retriever.build, settings)
    except Exception:  # noqa: BLE001 - 知识库异常不阻塞启动
        logger.exception("RAG 索引构建失败，服务将以空知识库启动")
        retriever = Retriever.empty(settings)

    tool_registry = build_default_registry()
    java_client = JavaToolClient(settings)
    semantic_cache = SemanticCache(settings)
    tool_result_cache = ToolResultCache(ttl_seconds=settings.tool_cache_ttl_seconds)
    orchestrator = Orchestrator(
        settings=settings,
        provider=provider,
        composer=composer,
        retriever=retriever,
        registry=tool_registry,
        java_client=java_client,
        cache=semantic_cache,
        tool_cache=tool_result_cache,
    )

    model_registry = ModelRegistry(settings)
    await asyncio.to_thread(model_registry.load_or_train)

    summarizer = SummarizationService(provider)
    eval_runner = EvalRunner(settings)

    application.state.container = ServiceContainer(
        settings=settings,
        provider=provider,
        composer=composer,
        retriever=retriever,
        tool_registry=tool_registry,
        java_client=java_client,
        orchestrator=orchestrator,
        cache=semantic_cache,
        tool_cache=tool_result_cache,
        model_registry=model_registry,
        summarizer=summarizer,
        eval_runner=eval_runner,
        started_at=started_at,
    )

    log_event(
        logger,
        "service.started",
        kb_chunks=retriever.chunk_count,
        kb_docs=retriever.document_count,
        model_loaded=model_registry.ready,
        model=model_registry.model_name,
        startup_seconds=round(time.perf_counter() - started_at, 2),
    )
    try:
        yield
    finally:
        await provider.close()
        await java_client.close()
        log_event(logger, "service.stopped")


def create_app() -> FastAPI:
    """创建 FastAPI 应用（工厂模式，便于测试）。"""
    app = FastAPI(
        title="GlucoPilot AI Service",
        description="糖航 · AI 驱动的糖尿病全周期管理平台 —— RAG 问答 / Agent / 血糖预测 / 离线评测",
        version="1.0.0",
        lifespan=lifespan,
        docs_url="/docs",
        redoc_url=None,
    )

    settings = get_settings()
    app.add_middleware(
        CORSMiddleware,
        allow_origins=settings.cors_origin_list or ["*"],
        allow_credentials=True,
        allow_methods=["*"],
        allow_headers=["*"],
    )
    app.add_middleware(TraceIdMiddleware)

    _register_exception_handlers(app)
    _register_routes(app)
    return app


def _container(request: Request) -> ServiceContainer:
    """从应用状态中取出依赖容器。"""
    return request.app.state.container  # type: ignore[no-any-return]


# ---------------------------------------------------------------------------
# 路由
# ---------------------------------------------------------------------------


def _register_routes(app: FastAPI) -> None:
    """注册 HTTP 路由。"""

    @app.get("/", include_in_schema=False)
    async def index(request: Request) -> dict[str, Any]:
        """服务索引，便于人工探活。"""
        container = _container(request)
        return {
            "service": "glucopilot-ai-service",
            "version": container.settings.app_version,
            "docs": "/docs",
            "endpoints": [
                "GET /health",
                "POST /v1/chat/stream",
                "POST /v1/rag/search",
                "POST /v1/predict/glucose",
                "POST /v1/eval/run",
                "GET /v1/kb/docs",
                "POST /v1/summarize",
            ],
        }

    @app.get("/health", response_model=HealthResponse, summary="健康检查")
    async def health(request: Request) -> HealthResponse:
        container = _container(request)
        healthy = container.retriever.chunk_count > 0
        return HealthResponse(
            status="UP" if healthy else "DEGRADED",
            provider=container.provider.name,
            kb_chunks=container.retriever.chunk_count,
            model_loaded=container.model_registry.ready,
        )

    @app.post("/v1/chat/stream", summary="流式对话（SSE）")
    async def chat_stream(payload: ChatRequest, request: Request) -> StreamingResponse:
        container = _container(request)
        trace_id = get_trace_id()

        async def event_stream() -> AsyncIterator[str]:
            token = set_trace_id(trace_id)
            finished = False
            try:
                async for event in container.orchestrator.run(payload, trace_id=trace_id):
                    if await request.is_disconnected():
                        log_event(logger, "chat.client_disconnected", session_id=payload.session_id)
                        return
                    if event.event == "done":
                        finished = True
                    yield format_sse(event.event, _ensure_jsonable(event.data))
                if not finished:
                    yield format_sse(
                        "done",
                        {
                            "promptTokens": 0,
                            "completionTokens": 0,
                            "latencyMs": 0.0,
                            "provider": container.provider.name,
                            "model": "",
                            "finishReason": "error",
                            "degraded": True,
                        },
                    )
            except asyncio.CancelledError:
                raise
            except Exception:  # noqa: BLE001 - 流已开始，只能以 error + done 收尾
                logger.exception("SSE 流处理异常")
                yield _sse_error("AI 服务暂时不可用，请稍后重试。")
                if not finished:
                    yield format_sse(
                        "done",
                        {
                            "promptTokens": 0,
                            "completionTokens": 0,
                            "latencyMs": 0.0,
                            "provider": settings.llm_provider,
                            "model": "template-composer",
                            "finishReason": "error",
                            "degraded": True,
                        },
                    )
            finally:
                reset_trace_id(token)

        return StreamingResponse(
            event_stream(),
            media_type="text/event-stream; charset=utf-8",
            headers=_SSE_HEADERS,
        )

    @app.get("/v1/cache/stats", response_model=dict[str, Any], summary="语义缓存统计")
    async def cache_stats(request: Request) -> dict[str, Any]:
        return await _container(request).cache.stats()

    @app.delete("/v1/cache", response_model=dict[str, Any], summary="清空语义缓存")
    async def cache_clear(request: Request) -> dict[str, Any]:
        removed = await _container(request).cache.clear()
        log_event(logger, "cache.cleared", removed=removed)
        return {"removed": removed}

    @app.get("/v1/tools/cache/stats", response_model=dict[str, Any], summary="工具结果缓存统计")
    async def tool_cache_stats(request: Request) -> dict[str, Any]:
        return await _container(request).tool_cache.stats()

    @app.post("/v1/rag/search", response_model=list[RagHit], summary="知识库检索")
    async def rag_search(payload: RagSearchRequest, request: Request) -> list[RagHit]:
        container = _container(request)
        hits = await asyncio.to_thread(
            container.retriever.search,
            payload.query,
            payload.top_k,
            intent=classify(payload.query).intent.value,
        )
        return [
            RagHit(
                doc_id=hit.doc_id,
                title=hit.title,
                category=hit.category,
                score=hit.score,
                snippet=hit.snippet,
            )
            for hit in hits
        ]

    @app.post("/v1/predict/glucose", response_model=PredictResponse, summary="血糖时序预测")
    async def predict_glucose(payload: PredictRequest, request: Request) -> PredictResponse:
        container = _container(request)
        readings = [(datetime.fromisoformat(item.ts), item.value) for item in payload.history]
        output = await asyncio.to_thread(
            container.model_registry.predict,
            readings,
            horizon_minutes=payload.horizon_minutes,
            step_minutes=payload.step_minutes,
            target_low=payload.target_low,
            target_high=payload.target_high,
        )
        return PredictResponse(
            model=output.model,
            points=[
                {"ts": point.ts, "value": point.value, "lower": point.lower, "upper": point.upper}
                for point in output.points
            ],
            risk_of_hypo=output.risk_of_hypo,
            risk_of_hyper=output.risk_of_hyper,
            note=output.note,
        )

    @app.post("/v1/eval/run", response_model=EvalRunResponse, summary="离线评测")
    async def run_eval(request: Request, payload: EvalRunRequest | None = None) -> EvalRunResponse:
        container = _container(request)
        return await container.eval_runner.run(payload)

    @app.get("/v1/kb/docs", response_model=list[KbDoc], summary="知识库文档清单")
    async def kb_docs(request: Request) -> list[KbDoc]:
        container = _container(request)
        return [KbDoc(**item) for item in container.retriever.document_stats()]

    @app.post("/v1/summarize", response_model=SummarizeResponse, summary="长会话摘要")
    async def summarize(payload: SummarizeRequest, request: Request) -> SummarizeResponse:
        container = _container(request)
        result = await container.summarizer.summarize(payload.messages, payload.max_chars)
        return SummarizeResponse(summary=result.summary, provider=result.provider)


# ---------------------------------------------------------------------------
# 错误处理
# ---------------------------------------------------------------------------


def _register_exception_handlers(app: FastAPI) -> None:
    """统一错误响应格式，避免把堆栈泄露给调用方。"""

    @app.exception_handler(RequestValidationError)
    async def validation_error_handler(request: Request, exc: RequestValidationError) -> JSONResponse:
        logger.warning(
            "请求参数校验失败",
            extra={"extra_fields": {"event": "http.validation_error", "path": request.url.path}},
        )
        return JSONResponse(
            status_code=422,
            content={
                "code": "validation_error",
                "message": "请求参数不合法",
                "detail": json.loads(json.dumps(exc.errors(), default=str)),
                "traceId": get_trace_id(),
            },
        )

    @app.exception_handler(Exception)
    async def unhandled_error_handler(request: Request, exc: Exception) -> JSONResponse:
        logger.exception("未捕获异常 path=%s", request.url.path)
        return JSONResponse(
            status_code=500,
            content={
                "code": "internal_error",
                "message": "服务内部错误，请稍后重试",
                "traceId": get_trace_id(),
            },
        )


def _ensure_jsonable(value: Any) -> Any:
    """把事件负载转换为可 JSON 序列化的结构（float 非有限值转为 None）。"""
    if isinstance(value, float):
        return value if value == value and value not in (float("inf"), float("-inf")) else None
    if isinstance(value, dict):
        return {key: _ensure_jsonable(item) for key, item in value.items()}
    if isinstance(value, (list, tuple)):
        return [_ensure_jsonable(item) for item in value]
    if isinstance(value, (str, int, bool)) or value is None:
        return value
    return str(value)


app = create_app()
