package com.glucopilot.community.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 糖友社区帖子。
 *
 * <p>发布后先进入 {@code PENDING}，由 AI 内容审核（{@code ContentModerationService}）判定：
 * 通过 -> {@code PUBLISHED}；疑似违规 -> 保持 {@code PENDING} 转人工；明确违规 -> {@code REJECTED}。</p>
 */
@Data
@TableName("post")
public class Post {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long patientId;

    private String title;

    private String content;

    /** JSON 数组字符串 */
    private String images;

    private String topic;

    private Integer likeCount;

    private Integer commentCount;

    private Integer viewCount;

    /** 热度分：like*3 + comment*5 + view*0.1，按时间衰减 */
    private BigDecimal hotScore;

    /** PENDING / PUBLISHED / REJECTED / HIDDEN */
    private String status;

    /** AI 审核得分 0~1，越高越安全 */
    private BigDecimal auditScore;

    private String auditReason;

    /** AI / MANUAL */
    private String auditSource;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer deleted;
}
