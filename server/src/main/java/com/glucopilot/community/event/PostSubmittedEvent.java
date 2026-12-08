package com.glucopilot.community.event;

/**
 * 帖子已提交（等待审核）事件。
 *
 * <p>发帖接口只负责「落库为 PENDING + 发事件」，真正的审核在
 * {@code PostAuditListener} 里异步完成。这样发帖接口的耗时与审核模型无关，
 * 审核服务再慢也不会拖慢发布体验。</p>
 *
 * @param postId    刚插入的帖子 ID
 * @param patientId 作者 ID
 */
public record PostSubmittedEvent(Long postId, Long patientId) {
}
