package com.glucopilot.ai.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * AI 会话。一个会话 = 一段连续的多轮对话。
 *
 * <p>关键设计：</p>
 * <ul>
 *   <li>{@code contextSummary} + {@code summarizedUntil} 构成「滚动摘要」上下文压缩机制：
 *       历史消息超过窗口后，把较早的轮次压缩成一段摘要，只把摘要 + 最近 N 轮回传给模型，
 *       既控制 token 成本，又保证长会话不丢关键信息。</li>
 *   <li>{@code totalPromptTokens}/{@code totalCompletionTokens} 用于成本核算与配额。</li>
 * </ul>
 */
@Data
@TableName("ai_conversation")
public class AiConversation {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 对外暴露的会话标识，客户端持有 */
    private String sessionId;

    private Long patientId;

    private String title;

    private Integer messageCount;

    private Integer totalPromptTokens;

    private Integer totalCompletionTokens;

    /** 滚动摘要 */
    private String contextSummary;

    /** 已完成摘要的消息序号（sequence_no）*/
    private Integer summarizedUntil;

    private String provider;

    /** ACTIVE / ARCHIVED */
    private String status;

    private LocalDateTime lastMessageAt;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer deleted;
}
