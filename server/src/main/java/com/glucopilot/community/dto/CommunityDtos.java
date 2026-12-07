package com.glucopilot.community.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 社区模块的出入参定义。
 *
 * <p>统一用嵌套 {@code record} 组织：record 天然不可变、语义即「值对象」，
 * 非常适合做接口出入参，也避免为 8 个结构各开一个文件。</p>
 *
 * <p>字段严格对齐 {@code docs/api.md} 第 4 节（患者端社区）与第 8.4 节（运营端内容审核）。</p>
 */
public final class CommunityDtos {

    private CommunityDtos() {
    }

    /**
     * 作者精简信息。
     *
     * <p>社区是「弱实名」场景，只暴露 id / 昵称 / 头像；
     * 手机号、诊断类型、血糖目标区间等 PII 一律不出网关。</p>
     */
    public record AuthorVO(Long id, String nickname, String avatar) {
    }

    /**
     * 帖子视图。
     *
     * @param images      图片地址列表（实体里存的是 JSON 数组字符串，出参时反序列化）
     * @param liked       当前患者是否已点赞；列表接口用一次批量查询填充，避免 N+1
     * @param status      PENDING / PUBLISHED / REJECTED / HIDDEN
     * @param auditScore  审核得分 0~1，越高越安全（运营端会用到）
     * @param auditReason 审核理由，规则/模型给出的可读解释
     */
    public record PostVO(
            Long id,
            String title,
            String content,
            String topic,
            List<String> images,
            Integer likeCount,
            Integer commentCount,
            Integer viewCount,
            boolean liked,
            String status,
            BigDecimal auditScore,
            String auditReason,
            AuthorVO author,
            LocalDateTime createdAt) {
    }

    /**
     * 发帖入参。
     *
     * <p>长度上限同时对齐数据库列宽与产品规则：标题 120、正文 5000、话题 32、图片最多 9 张。</p>
     */
    public record PostCreateReq(
            @NotBlank(message = "标题不能为空")
            @Size(max = 120, message = "标题最多 120 个字符")
            String title,

            @NotBlank(message = "正文不能为空")
            @Size(max = 5000, message = "正文最多 5000 个字符")
            String content,

            @Size(max = 32, message = "话题最多 32 个字符")
            String topic,

            @Size(max = 9, message = "最多上传 9 张图片")
            List<@Size(max = 255, message = "单张图片地址最长 255 个字符") String> images) {
    }

    /**
     * 发帖结果。
     *
     * <p>前端据此决定提示语：「已发布」还是「已提交，审核通过后可见」。
     * 被拒绝时 {@code auditReason} 会带出原因，便于用户修改后重发。</p>
     */
    public record PostCreateResp(Long id, String status, String auditReason) {
    }

    /** 点赞结果；重复点赞时同样返回 {@code liked=true}，保证接口幂等。 */
    public record LikeVO(boolean liked, int likeCount) {
    }

    /** 评论视图。 */
    public record CommentVO(
            Long id,
            Long postId,
            Long parentId,
            String content,
            Integer likeCount,
            String status,
            AuthorVO author,
            LocalDateTime createdAt) {
    }

    /** 评论入参；{@code parentId} 缺省或传 0 表示一级评论。 */
    public record CommentCreateReq(
            @NotBlank(message = "评论内容不能为空")
            @Size(max = 500, message = "评论最多 500 个字符")
            String content,

            Long parentId) {
    }

    /** 运营端审核入参。 */
    public record AuditReq(
            @NotBlank(message = "审核动作不能为空")
            @Pattern(regexp = "APPROVE|REJECT", message = "action 仅支持 APPROVE / REJECT")
            String action,

            @Size(max = 200, message = "审核理由最多 200 个字符")
            String reason) {
    }

    /** 话题聚合（名称 + 已发布帖子数）。 */
    public record TopicVO(String name, long count) {
    }
}
