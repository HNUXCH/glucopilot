package com.glucopilot.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 患者对 AI 回答的反馈（👍 / 👎）。
 *
 * <p>点踩的样本就是 badcase 池：运营端能看到问题集中在哪、并导出成评测用例草稿。
 * 同一患者对同一条消息只有一票，改主意时更新而不是追加。</p>
 */
@Data
@TableName("ai_feedback")
public class AiFeedback {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 被评价的助手消息 ID */
    private Long messageId;

    private Long conversationId;

    private Long patientId;

    /** 1 = 有帮助，-1 = 没帮助 */
    private Integer rating;

    /** 点踩原因枚举值，点赞时为空 */
    private String reason;

    private String comment;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
