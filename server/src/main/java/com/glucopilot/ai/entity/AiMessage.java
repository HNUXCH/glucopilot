package com.glucopilot.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * AI 对话消息。同时承担「审计日志」职责 —— 每一次回答都能还原：
 * 用了哪个模型、检索到哪些知识片段、调用了哪些工具、首字节与总耗时、消耗多少 token。
 */
@Data
@TableName("ai_message")
public class AiMessage {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    private String sessionId;

    /** 客户端幂等键，用于网络重试去重 */
    private String clientMsgId;

    /** 会话内自增序号，用于上下文压缩定位 */
    private Integer sequenceNo;

    /** user / assistant / system / tool */
    private String role;

    private String content;

    /** 意图分类：NUTRITION / GLUCOSE_QUERY / MEDICATION / EMERGENCY ... */
    private String intent;

    /** RAG 命中片段的 JSON 快照 */
    private String retrievedChunks;

    /** 工具调用链的 JSON 快照 */
    private String toolCalls;

    private Integer promptTokens;

    private Integer completionTokens;

    /** 完整耗时 */
    private Integer latencyMs;

    /** 首 Token 延迟 */
    private Integer firstTokenMs;

    private String model;

    private String provider;

    /** stop / length / error / fallback */
    private String finishReason;

    private String errorCode;

    private LocalDateTime createdAt;
}
