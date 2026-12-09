package com.glucopilot.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.glucopilot.ai.config.AiProperties;
import com.glucopilot.ai.dto.AiDtos;
import com.glucopilot.ai.entity.AiConversation;
import com.glucopilot.ai.entity.AiMessage;
import com.glucopilot.ai.support.AiCircuitBreaker;
import com.glucopilot.ai.support.SseSession;
import com.glucopilot.ai.support.StreamGuard;
import com.glucopilot.ai.support.TokenEstimator;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.event.GlucoseRecordedEvent;
import com.glucopilot.common.exception.BizException;
import com.glucopilot.common.util.SimpleRateLimiter;
import com.glucopilot.patient.entity.Patient;
import com.glucopilot.patient.mapper.PatientMapper;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * AI 健康顾问的核心编排器。
 *
 * <h2>一次对话的完整生命周期</h2>
 * <pre>
 *  HTTP 请求（Tomcat 线程）
 *    1. 校验 AI 开关 / 每小时限流 / 每日配额
 *    2. 会话获取或创建（越权校验）
 *    3. 并发闸门 StreamGuard.tryAcquire —— 失败立刻 429，不排队
 *    4. 创建 SseEmitter 并立即返回  →  Tomcat 线程释放
 *  ↓
 *  工作线程（aiStreamExecutor）
 *    5. 幂等检查：同一 clientMsgId 直接重放上一次回答
 *    6. 用户消息落库 + 分配 sequence_no
 *    7. ContextBuilder 组装「滚动摘要 + 滑动窗口」上下文
 *    8. 发送 meta 事件
 *    9. 熔断器允许则调用 Python SSE，逐事件转发 delta / citation / tool
 *   10. 异常 → 熔断计数 + 本地规则降级（仍给可用答案）
 *   11. 助手消息落库，发送 done，关闭流
 *   12. 异步触发上下文压缩
 *   13. finally 释放闸门
 * </pre>
 *
 * <h2>为什么这样设计</h2>
 * <ul>
 *   <li><b>不在 Tomcat 线程上读流</b>：SSE 持续数秒到数十秒，占用容器线程会导致整站吞吐塌陷。</li>
 *   <li><b>闸门失败即拒</b>：排队会放大首字节延迟，交互式场景宁可快速失败。</li>
 *   <li><b>降级而非报错</b>：AI 依赖外部模型，可用性天然低于自身服务，
 *       必须用熔断 + 本地规则兜底，保证功能可用性不随外部依赖波动。</li>
 * </ul>
 */
@Slf4j
@Service
public class AiChatService {

    private final AiProperties properties;
    private final ConversationService conversationService;
    private final ContextBuilder contextBuilder;
    private final AiClient aiClient;
    private final AiCircuitBreaker circuitBreaker;
    private final StreamGuard streamGuard;
    private final FallbackAnswerService fallbackAnswerService;
    private final SimpleRateLimiter rateLimiter;
    private final com.glucopilot.system.service.AppConfigService configService;
    private final PatientMapper patientMapper;
    private final ObjectMapper objectMapper;
    private final ThreadPoolExecutor streamExecutor;
    private final ThreadPoolExecutor persistExecutor;

    public AiChatService(AiProperties properties,
                         ConversationService conversationService,
                         ContextBuilder contextBuilder,
                         AiClient aiClient,
                         AiCircuitBreaker circuitBreaker,
                         StreamGuard streamGuard,
                         FallbackAnswerService fallbackAnswerService,
                         SimpleRateLimiter rateLimiter,
                         com.glucopilot.system.service.AppConfigService configService,
                         PatientMapper patientMapper,
                         ObjectMapper objectMapper,
                         @Qualifier("aiStreamExecutor") ThreadPoolExecutor streamExecutor,
                         @Qualifier("aiPersistExecutor") ThreadPoolExecutor persistExecutor) {
        this.properties = properties;
        this.conversationService = conversationService;
        this.contextBuilder = contextBuilder;
        this.aiClient = aiClient;
        this.circuitBreaker = circuitBreaker;
        this.streamGuard = streamGuard;
        this.fallbackAnswerService = fallbackAnswerService;
        this.rateLimiter = rateLimiter;
        this.configService = configService;
        this.patientMapper = patientMapper;
        this.objectMapper = objectMapper;
        this.streamExecutor = streamExecutor;
        this.persistExecutor = persistExecutor;
    }

    /**
     * 发起一次流式对话。
     */
    public SseEmitter chat(Long patientId, AiDtos.ChatReq req) {
        if (!configService.getBoolean("ai.enabled", true)) {
            throw new BizException(ErrorCode.CONFLICT, "AI 健康顾问正在维护中，请稍后再试");
        }

        // 1. 每小时频率限制（防刷）
        int hourly = properties.getRateLimitPerHour();
        if (!rateLimiter.tryAcquire("ai:hourly:" + patientId, hourly, 3600)) {
            throw new BizException(ErrorCode.RATE_LIMITED, "提问太频繁啦，休息一下再聊～");
        }

        // 2. 每日配额
        long todayCount = countTodayMessages(patientId);
        int dailyQuota = properties.getDailyQuota();
        if (todayCount >= dailyQuota) {
            throw new BizException(ErrorCode.RATE_LIMITED, "今日 AI 对话次数已达上限（" + dailyQuota + " 次），明天再来找我吧");
        }

        // 3. 会话
        AiConversation conversation = conversationService.getOrCreate(patientId, req.sessionId());

        // 4. 并发闸门
        if (!streamGuard.tryAcquire(patientId)) {
            throw new BizException(ErrorCode.RATE_LIMITED, "当前有正在进行的对话，请等待回复完成后再提问");
        }

        SseEmitter emitter = new SseEmitter(properties.getStreamTimeout().toMillis());
        SseSession session = new SseSession(
                emitter,
                properties.getSlowClientThresholdMs(),
                cost -> streamGuard.recordSlowClient());

        AtomicBoolean released = new AtomicBoolean(false);
        Runnable releaseOnce = () -> {
            if (released.compareAndSet(false, true)) {
                streamGuard.release(patientId);
            }
        };
        emitter.onCompletion(releaseOnce);
        emitter.onTimeout(() -> {
            session.markClosed("客户端超时");
            releaseOnce.run();
        });
        emitter.onError(ex -> {
            log.debug("SSE 连接异常: {}", ex.getMessage());
            releaseOnce.run();
        });

        try {
            streamExecutor.execute(() -> {
                try {
                    runStream(patientId, conversation, req, session);
                } catch (Exception ex) {
                    log.error("AI 流式处理异常 sessionId={}", conversation.getSessionId(), ex);
                    streamGuard.recordFailure();
                    session.completeWithError(ErrorCode.INTERNAL_ERROR.code(), "回答生成失败，请稍后重试");
                } finally {
                    releaseOnce.run();
                }
            });
        } catch (RejectedExecutionException ex) {
            releaseOnce.run();
            throw new BizException(ErrorCode.RATE_LIMITED, "系统繁忙，请稍后再试");
        }

        return emitter;
    }

    private void runStream(Long patientId, AiConversation conversation, AiDtos.ChatReq req, SseSession session) {
        // A. 幂等：同一 clientMsgId 不重复调用模型
        AiMessage duplicated = conversationService.findUserMessage(conversation, req.clientMsgId());
        if (duplicated != null) {
            replay(conversation, duplicated, session);
            return;
        }

        // B. 用户消息落库
        AiMessage userMessage = conversationService.appendUserMessage(conversation, req.message(), req.clientMsgId());

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("sessionId", conversation.getSessionId());
        meta.put("messageId", userMessage.getId());
        meta.put("intent", null);
        meta.put("degraded", false);
        session.emit("meta", meta);

        // C. 上下文
        List<AiMessage> recent = conversationService.recentMessages(
                conversation.getId(), Math.max(properties.getContextMaxTurns() * 2, 20));
        ContextBuilder.BuiltContext context = contextBuilder.build(conversation, recent, userMessage.getId());

        AiDtos.AiChatRequest request = new AiDtos.AiChatRequest(
                conversation.getSessionId(),
                patientId,
                req.message(),
                context.history(),
                context.summary(),
                buildPatientContext(patientId));

        long start = System.currentTimeMillis();
        List<JsonNode> citations = new ArrayList<>();
        List<JsonNode> tools = new ArrayList<>();
        StringBuilder answer = new StringBuilder();
        AtomicInteger promptTokens = new AtomicInteger(0);
        AtomicInteger completionTokens = new AtomicInteger(0);
        AtomicReference<String> provider = new AtomicReference<>("unknown");
        AtomicReference<String> model = new AtomicReference<>(null);
        AtomicBoolean cacheHit = new AtomicBoolean(false);
        AtomicReference<Double> cacheSimilarity = new AtomicReference<>();
        AtomicReference<String> intent = new AtomicReference<>(null);
        AtomicReference<String> finishReason = new AtomicReference<>("stop");
        AtomicLong firstTokenAt = new AtomicLong(0);

        boolean degraded = false;
        String errorCode = null;

        try {
            if (!circuitBreaker.allowRequest()) {
                throw new AiClient.AiServiceException("CIRCUIT_OPEN", "AI 服务熔断中");
            }

            boolean completed = aiClient.streamChat(request, (event, data) -> {
                switch (event) {
                    case "meta" -> {
                        String i = data.path("intent").asText(null);
                        if (i != null) {
                            intent.set(i);
                            Map<String, Object> intentPayload = new LinkedHashMap<>();
                            intentPayload.put("intent", i);
                            session.emit("intent", intentPayload);
                        }
                    }
                    case "tool" -> {
                        tools.add(data);
                        if (!session.emit("tool", toMap(data))) {
                            return false;
                        }
                    }
                    case "citation" -> {
                        citations.add(data);
                        if (!session.emit("citation", toMap(data))) {
                            return false;
                        }
                    }
                    case "delta" -> {
                        String text = data.path("text").asText("");
                        if (!text.isEmpty()) {
                            if (firstTokenAt.get() == 0) {
                                long ttft = System.currentTimeMillis() - start;
                                firstTokenAt.set(System.currentTimeMillis());
                                streamGuard.recordTtft(ttft);
                            }
                            answer.append(text);
                            Map<String, Object> delta = new LinkedHashMap<>();
                            delta.put("text", text);
                            if (!session.emit("delta", delta)) {
                                return false;
                            }
                        }
                    }
                    case "done" -> {
                        promptTokens.set(data.path("promptTokens").asInt(promptTokens.get()));
                        completionTokens.set(data.path("completionTokens").asInt(completionTokens.get()));
                        if (data.hasNonNull("provider")) {
                            provider.set(data.path("provider").asText());
                        }
                        if (data.hasNonNull("model")) {
                            model.set(data.path("model").asText());
                        }
                        if (data.hasNonNull("finishReason")) {
                            finishReason.set(data.path("finishReason").asText());
                        }
                        if (data.path("cacheHit").asBoolean(false)) {
                            cacheHit.set(true);
                        }
                        if (data.hasNonNull("cacheSimilarity")) {
                            cacheSimilarity.set(data.path("cacheSimilarity").asDouble());
                        }
                    }
                    case "error" -> {
                        log.warn("AI 服务返回错误: {}", data);
                        finishReason.set("error");
                    }
                    default -> {
                        // 未知事件直接透传，便于 AI 服务演进时向前兼容
                        session.emit(event, toMap(data));
                    }
                }
                return !session.isClosed();
            });

            if (!completed) {
                // 没有收到 done：可能是客户端断开，也可能是服务端提前结束
                if (!session.isClosed()) {
                    finishReason.set("length");
                }
            } else {
                circuitBreaker.onSuccess();
            }
        } catch (AiClient.AiServiceException ex) {
            errorCode = ex.code();
            finishReason.set("error");
            circuitBreaker.onFailure();
            log.warn("AI 调用失败 code={} msg={}", ex.code(), ex.getMessage());

            if (properties.isFallbackEnabled() && !session.isClosed()) {
                degraded = true;
                streamGuard.recordFallback();
                String fallbackText = fallbackAnswerService.answer(patientId, req.message());                answer.setLength(0);
                answer.append(fallbackText);
                cursorChunks(fallbackText, 28, chunk -> {
                    Map<String, Object> delta = new LinkedHashMap<>();
                    delta.put("text", chunk);
                    session.emit("delta", delta);
                });
                provider.set("fallback");
                finishReason.set("fallback");
            }
        }

        long latency = System.currentTimeMillis() - start;
        int ttft = firstTokenAt.get() == 0 ? (int) latency : (int) (firstTokenAt.get() - start);

        // D. 落库
        String assistantContent = answer.length() == 0
                ? (degraded ? "智能服务暂时不可用，请稍后再试。" : "抱歉，我暂时没有生成有效回答，请换个问法试试。")
                : answer.toString();

        ConversationService.AssistantPayload payload = new ConversationService.AssistantPayload(
                assistantContent,
                intent.get(),
                citations.isEmpty() ? null : writeJson(citations),
                tools.isEmpty() ? null : writeJson(tools),
                promptTokens.get(),
                completionTokens.get(),
                (int) latency,
                ttft,
                model.get(),
                provider.get(),
                finishReason.get(),
                errorCode);

        AiMessage assistantMessage = null;
        try {
            assistantMessage = conversationService.appendAssistantMessage(conversation, payload);
            conversationService.accumulate(conversation, 2, promptTokens.get(), completionTokens.get());
        } catch (Exception ex) {
            log.error("AI 消息落库失败", ex);
        }

        Map<String, Object> done = new LinkedHashMap<>();
        done.put("sessionId", conversation.getSessionId());
        done.put("messageId", assistantMessage == null ? null : assistantMessage.getId());
        done.put("promptTokens", promptTokens.get());
        done.put("completionTokens", completionTokens.get());
        done.put("latencyMs", latency);
        done.put("firstTokenMs", ttft);
        done.put("provider", provider.get());
        done.put("degraded", degraded);
        done.put("cacheHit", cacheHit.get());
        if (cacheSimilarity.get() != null) {
            done.put("cacheSimilarity", cacheSimilarity.get());
        }
        session.emit("done", done);
        session.complete();

        streamGuard.recordDuration(latency);
        if (degraded) {
            // 降级指标的计数已在 catch 分支记录，这里不重复
            log.info("会话以降级模式结束 sessionId={} latency={}ms", conversation.getSessionId(), latency);
        } else if (errorCode == null) {
            streamGuard.recordSuccess();
        } else {
            streamGuard.recordFailure();
        }

        // E. 异步上下文压缩（不阻塞流）
        maybeCompressAsync(conversation, patientId);
    }

    /**
     * 幂等重放：客户端重试时把上一次的回答按 delta 重新推一遍，
     * 避免模型重复调用产生两倍成本，也避免用户看到两条相同提问。
     */
    private void replay(AiConversation conversation, AiMessage userMessage, SseSession session) {
        AiMessage reply = conversationService.findReplyOf(conversation, userMessage.getSequenceNo());

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("sessionId", conversation.getSessionId());
        meta.put("messageId", userMessage.getId());
        meta.put("replayed", true);
        session.emit("meta", meta);

        if (reply == null) {
            session.completeWithError(ErrorCode.CONFLICT.code(), "上一次提问尚未完成回答，请稍后刷新查看");
            return;
        }

        cursorChunks(reply.getContent(), 40, chunk -> {
            Map<String, Object> delta = new LinkedHashMap<>();
            delta.put("text", chunk);
            session.emit("delta", delta);
        });

        Map<String, Object> done = new LinkedHashMap<>();
        done.put("sessionId", conversation.getSessionId());
        done.put("messageId", reply.getId());
        done.put("replayed", true);
        done.put("provider", reply.getProvider());
        done.put("latencyMs", reply.getLatencyMs());
        session.emit("done", done);
        session.complete();
        streamGuard.recordSuccess();
    }

    private void maybeCompressAsync(AiConversation conversation, Long patientId) {
        try {
            persistExecutor.execute(() -> {
                try {
                    AiConversation latest = conversationService.bySession(conversation.getSessionId());
                    if (latest == null) {
                        return;
                    }
                    List<AiMessage> all = conversationService.messages(latest.getId());
                    if (!contextBuilder.shouldSummarize(latest, all.size())) {
                        return;
                    }
                    int summarizedUntil = latest.getSummarizedUntil() == null ? 0 : latest.getSummarizedUntil();
                    List<AiDtos.AiHistoryMessage> candidates =
                            contextBuilder.summaryCandidates(all, summarizedUntil, properties.getContextMaxTurns() * 2);
                    if (candidates.size() < 4) {
                        return;
                    }
                    JsonNode resp = aiClient.postJson("/v1/summarize",
                            new AiDtos.SummarizeRequest(candidates, 400));
                    String summary = resp.path("summary").asText("");
                    if (!summary.isBlank()) {
                        int lastSeq = all.get(Math.max(0, all.size() - properties.getContextMaxTurns() * 2 - 1)).getSequenceNo();
                        conversationService.updateSummary(latest.getId(), summary, lastSeq);
                        log.info("上下文已压缩 sessionId={} 摘要长度={} 已摘要至 seq={}",
                                latest.getSessionId(), summary.length(), lastSeq);
                    }
                } catch (Exception ex) {
                    log.warn("上下文压缩失败（不影响主流程）: {}", ex.getMessage());
                }
            });
        } catch (Exception ex) {
            log.warn("提交上下文压缩任务失败: {}", ex.getMessage());
        }
    }

    private AiDtos.AiPatientContext buildPatientContext(Long patientId) {
        try {
            Patient patient = patientMapper.selectById(patientId);
            if (patient == null) {
                return null;
            }
            Integer age = patient.getBirthYear() == null ? null : LocalDate.now().getYear() - patient.getBirthYear();
            return new AiDtos.AiPatientContext(
                    patient.getNickname(),
                    patient.getDiabetesType(),
                    patient.getTargetLow() == null ? null : patient.getTargetLow().doubleValue(),
                    patient.getTargetHigh() == null ? null : patient.getTargetHigh().doubleValue(),
                    age);
        } catch (Exception ex) {
            log.warn("读取患者上下文失败: {}", ex.getMessage());
            return null;
        }
    }

    private long countTodayMessages(Long patientId) {
        try {
            LocalDateTime dayStart = LocalDate.now().atStartOfDay();
            return conversationService.countUserMessagesToday(patientId, dayStart);
        } catch (Exception ex) {
            log.warn("统计今日对话数失败: {}", ex.getMessage());
            return 0;
        }
    }

    /** 把回答切块推送，模拟流式观感（降级路径使用）。 */
    private void cursorChunks(String text, int chunkSize, java.util.function.Consumer<String> consumer) {
        if (text == null || text.isEmpty()) {
            return;
        }
        for (int i = 0; i < text.length(); i += chunkSize) {
            consumer.accept(text.substring(i, Math.min(text.length(), i + chunkSize)));
            try {
                Thread.sleep(12);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private Map<String, Object> toMap(JsonNode node) {
        @SuppressWarnings("unchecked")
        Map<String, Object> map = objectMapper.convertValue(node, Map.class);
        return map;
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return null;
        }
    }

    /** 供管理端展示的实时状态。 */
    public Map<String, Object> runtimeStatus() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("activeStreams", streamGuard.activeCount());
        map.put("gateMode", streamGuard.gateMode());
        map.put("circuitState", circuitBreaker.state());
        map.put("maxConcurrentStreams", properties.getMaxConcurrentStreams());
        map.put("aiHealthy", aiClient.healthCheck());
        return map;
    }
}
