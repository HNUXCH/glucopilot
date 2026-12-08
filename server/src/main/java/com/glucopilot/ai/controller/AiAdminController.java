package com.glucopilot.ai.controller;

import com.glucopilot.ai.dto.AiDtos;
import com.glucopilot.ai.entity.AiConversation;
import com.glucopilot.ai.entity.AiEvalRun;
import com.glucopilot.ai.entity.AiMessage;
import com.glucopilot.ai.mapper.AiMessageMapper;
import com.glucopilot.ai.service.AiChatService;
import com.glucopilot.ai.service.AiClient;
import com.glucopilot.ai.service.AiEvalService;
import com.glucopilot.ai.service.AiFeedbackService;
import com.glucopilot.ai.service.ConversationService;
import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.util.RowMaps;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营端 AI 管理接口：会话审计、运行指标、知识库检索测试、评测。
 */
@RestController
@RequestMapping("/api/v1/admin/ai")
public class AiAdminController {

    private final ConversationService conversationService;
    private final AiChatService aiChatService;
    private final AiEvalService evalService;
    private final AiFeedbackService feedbackService;
    private final AiClient aiClient;
    private final AiMessageMapper messageMapper;
    private final com.glucopilot.patient.mapper.PatientMapper patientMapper;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public AiAdminController(ConversationService conversationService,
                             AiChatService aiChatService,
                             AiEvalService evalService,
                             AiClient aiClient,
                             AiMessageMapper messageMapper,
                             com.glucopilot.patient.mapper.PatientMapper patientMapper,
                             com.fasterxml.jackson.databind.ObjectMapper objectMapper,
                                AiFeedbackService feedbackService) {
        this.conversationService = conversationService;
        this.aiChatService = aiChatService;
        this.evalService = evalService;
        this.feedbackService = feedbackService;
        this.aiClient = aiClient;
        this.messageMapper = messageMapper;
        this.patientMapper = patientMapper;
        this.objectMapper = objectMapper;
    }

    /** 全平台会话列表，可按患者过滤。 */
    @GetMapping("/conversations")
    public ApiResponse<PageResult<AiDtos.ConversationVO>> conversations(
            @RequestParam(required = false) Long patientId,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        var result = conversationService.pageAll(patientId, page, Math.min(size, 100));
        // 批量取患者昵称，避免每行一次查询（N+1）
        java.util.List<Long> ids = result.getRecords().stream()
                .map(AiConversation::getPatientId).distinct().toList();
        java.util.Map<Long, String> nicknameMap = new java.util.HashMap<>();
        if (!ids.isEmpty()) {
            patientMapper.selectBatchIds(ids).forEach(p -> nicknameMap.put(p.getId(), p.getNickname()));
        }
        return ApiResponse.ok(PageResult.of(result, c -> toVO(c, nicknameMap.get(c.getPatientId()))));
    }

    /** 完整对话内容，含 RAG 出处、工具调用、耗时等审计字段。 */
    @GetMapping("/conversations/{sessionId}/messages")
    public ApiResponse<List<AiDtos.MessageVO>> messages(@PathVariable String sessionId) {
        AiConversation conv = conversationService.bySession(sessionId);
        if (conv == null) {
            return ApiResponse.ok(List.of());
        }
        List<AiDtos.MessageVO> list = conversationService.messages(conv.getId()).stream()
                .map(this::toAuditVO)
                .toList();
        return ApiResponse.ok(list);
    }

    /** 运行指标：延迟分位、意图分布、token 消耗。 */
    @GetMapping("/stats")
    public ApiResponse<Map<String, Object>> stats(@RequestParam(defaultValue = "7") int days) {
        LocalDateTime from = LocalDate.now().minusDays(Math.max(days, 1)).atStartOfDay();
        Map<String, Object> result = new LinkedHashMap<>();

        Map<String, Object> latency = messageMapper.latencyStats(from);
        result.put("totalChats", RowMaps.lng(latency, "cnt", 0));
        result.put("avgLatencyMs", RowMaps.dblRounded(latency, "avg_latency", 0, 0));
        result.put("avgFirstTokenMs", RowMaps.dblRounded(latency, "avg_ttft", 0, 0));
        result.put("maxLatencyMs", RowMaps.lng(latency, "max_latency", 0));

        Map<String, Object> tokens = messageMapper.tokenStats(from);
        result.put("promptTokens", RowMaps.lng(tokens, "prompt_tokens", 0));
        result.put("completionTokens", RowMaps.lng(tokens, "completion_tokens", 0));

        result.put("intentDistribution", messageMapper.intentDistribution(from).stream()
                .map(r -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    String name = RowMaps.str(r, "intent", "UNKNOWN");
                    long cnt = RowMaps.lng(r, "cnt", 0);
                    m.put("name", name);
                    m.put("intent", name);
                    m.put("count", cnt);
                    m.put("value", cnt);
                    return m;
                })
                .toList());
        result.put("providerUsage", messageMapper.providerDistribution(from).stream()
                .map(r -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    String name = RowMaps.str(r, "provider", "unknown");
                    long cnt = RowMaps.lng(r, "cnt", 0);
                    m.put("name", name);
                    m.put("provider", name);
                    m.put("count", cnt);
                    m.put("value", cnt);
                    return m;
                })
                .toList());
        return ApiResponse.ok(result);
    }

    /** 实时运行状态：活跃流、熔断器、AI 服务健康度。用于运维看板。 */
    @GetMapping("/runtime")
    public ApiResponse<Map<String, Object>> runtime() {
        return ApiResponse.ok(aiChatService.runtimeStatus());
    }

    @PostMapping("/eval/run")
    public ApiResponse<AiDtos.EvalRunVO> runEval(@RequestBody(required = false) Map<String, String> body) {
        String name = body == null ? null : body.get("name");
        AiEvalRun run = evalService.runGoldenSet(name);
        return ApiResponse.ok(toEvalVO(run));
    }

    @GetMapping("/eval/runs")
    public ApiResponse<PageResult<AiDtos.EvalRunVO>> evalRuns(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size) {
        return ApiResponse.ok(PageResult.of(evalService.page(page, Math.min(size, 50)), this::toEvalVO));
    }

    /** 知识库文档清单。 */
    @GetMapping("/kb/docs")
    public ApiResponse<Object> kbDocs() {
        try {
            return ApiResponse.ok(aiClient.getJson("/v1/kb/docs"));
        } catch (Exception ex) {
            return ApiResponse.ok(List.of());
        }
    }

    /** 检索测试：运营人员输入问题，直接看混合检索命中了哪些片段。 */
    @PostMapping("/kb/search")
    public ApiResponse<Object> kbSearch(@RequestBody Map<String, Object> body) {
        try {
            return ApiResponse.ok(aiClient.postJson("/v1/rag/search", body));
        } catch (Exception ex) {
            return ApiResponse.ok(List.of());
        }
    }

    private AiDtos.ConversationVO toVO(AiConversation c, String nickname) {
        return new AiDtos.ConversationVO(c.getSessionId(), c.getTitle(), c.getMessageCount(), c.getProvider(),
                c.getLastMessageAt() == null ? null : c.getLastMessageAt().toString(), nickname);
    }

    private AiDtos.MessageVO toAuditVO(AiMessage m) {
        return new AiDtos.MessageVO(m.getId(), m.getRole(), m.getContent(), m.getIntent(),
                m.getCreatedAt() == null ? null : m.getCreatedAt().toString(),
                parseJsonArray(m.getRetrievedChunks()), parseJsonArray(m.getToolCalls()),
                m.getLatencyMs(), m.getFirstTokenMs(),
                m.getPromptTokens(), m.getCompletionTokens(), m.getProvider(), m.getModel());
    }

    /**
     * 把库里存的 JSON 字符串反序列化成数组再返回。
     *
     * <p>审计接口的消费方是表格/列表 UI，直接给字符串会让前端把它当数组遍历
     * （结果是逐字符渲染）。在服务端解析一次，前端契约更清晰，也避免每个端各写一份解析。</p>
     */
    private Object parseJsonArray(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(raw);
        } catch (Exception ex) {
            // 历史脏数据不阻断审计查询，降级为原样返回
            return raw;
        }
    }

    private AiDtos.EvalRunVO toEvalVO(AiEvalRun run) {
        return new AiDtos.EvalRunVO(run.getId(), run.getName(), run.getTotalCases(), run.getPassedCases(),
                run.getRecallAtK() == null ? null : run.getRecallAtK().doubleValue(),
                run.getMrr() == null ? null : run.getMrr().doubleValue(),
                run.getFaithfulness() == null ? null : run.getFaithfulness().doubleValue(),
                run.getRefusalAcc() == null ? null : run.getRefusalAcc().doubleValue(),
                run.getDurationMs(),
                run.getCreatedAt() == null ? null : run.getCreatedAt().toString());
    }

    /** 反馈列表（点踩样本即 badcase 池）。 */
    @GetMapping("/feedback")
    public ApiResponse<PageResult<AiDtos.FeedbackDetailVO>> feedback(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) Integer rating) {
        return ApiResponse.ok(feedbackService.page(page, size, rating));
    }

    /** 反馈概览：好评率、点踩原因分布。 */
    @GetMapping("/feedback/stats")
    public ApiResponse<Object> feedbackStats(@RequestParam(defaultValue = "7") int days) {
        return ApiResponse.ok(feedbackService.stats(days));
    }

    /** 把点踩样本导出成评测用例草稿（JSON），人工补 must_include 后并入 golden set。 */
    @GetMapping("/feedback/golden-drafts")
    public ApiResponse<Object> goldenDrafts(@RequestParam(defaultValue = "20") int limit) {
        return ApiResponse.ok(feedbackService.exportGoldenDrafts(limit));
    }
}
