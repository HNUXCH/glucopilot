package com.glucopilot.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * AI 模块的请求 / 响应对象。使用嵌套 record 聚合，避免 DTO 文件爆炸。
 */
public final class AiDtos {

    private AiDtos() {
    }

    /** 患者端发起对话。 */
    public record ChatReq(
            @Size(max = 64, message = "sessionId 过长") String sessionId,
            @NotBlank(message = "消息内容不能为空") @Size(max = 2000, message = "单条消息不能超过 2000 字") String message,
            /** 客户端生成的幂等键，网络重试时不变 */
            @Size(max = 64) String clientMsgId
    ) {
    }

    /** 会话摘要。 {@code patientNickname} 仅运营端审计接口返回。 */
    public record ConversationVO(
            String sessionId,
            String title,
            Integer messageCount,
            String provider,
            String lastMessageAt,
            String patientNickname
    ) {
    }

    /** 消息视图。 */
    public record MessageVO(
            Long id,
            String role,
            String content,
            String intent,
            String createdAt,
            // 以下仅运营端审计时返回
            /** 已反序列化为数组的 RAG 命中片段，便于前端直接遍历 */
            Object retrievedChunks,
            /** 已反序列化为数组的工具调用链 */
            Object toolCalls,
            Integer latencyMs,
            Integer firstTokenMs,
            Integer promptTokens,
            Integer completionTokens,
            String provider,
            String model
    ) {
    }

    /** 内部调用 AI 服务的请求体。 */
    public record AiChatRequest(
            String sessionId,
            Long patientId,
            String message,
            List<AiHistoryMessage> history,
            String summary,
            AiPatientContext context
    ) {
    }

    public record AiHistoryMessage(String role, String content) {
    }

    public record AiPatientContext(
            String nickname,
            String diabetesType,
            Double targetLow,
            Double targetHigh,
            Integer age
    ) {
    }

    public record SummarizeRequest(List<AiHistoryMessage> messages, int maxChars) {
    }

    public record SummarizeResponse(String summary) {
    }

    public record EvalRunVO(
            Long id,
            String name,
            Integer total,
            Integer passed,
            Double recallAtK,
            Double mrr,
            Double faithfulness,
            Double refusalAcc,
            Long durationMs,
            String createdAt
    ) {
    }

    /** 提交反馈的请求体。 */
    public record FeedbackReq(
            @jakarta.validation.constraints.NotNull(message = "rating 不能为空")
            Integer rating,
            String reason,
            @jakarta.validation.constraints.Size(max = 500, message = "补充说明不能超过 500 字")
            String comment
    ) {
    }

    /** 提交后的回执。 */
    public record FeedbackVO(
            Long id,
            Long messageId,
            Integer rating,
            String reason,
            String comment
    ) {
    }

    /** 运营端反馈详情：把问题与答案回查出来，避免前端多次请求。 */
    public record FeedbackDetailVO(
            Long id,
            Long messageId,
            Long patientId,
            Integer rating,
            String reason,
            String comment,
            String question,
            String answer,
            String intent,
            java.util.List<String> retrievedDocs,
            String updatedAt
    ) {
    }
}
