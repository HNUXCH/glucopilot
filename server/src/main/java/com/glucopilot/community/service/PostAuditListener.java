package com.glucopilot.community.service;

import com.glucopilot.community.event.PostSubmittedEvent;
import java.util.concurrent.RejectedExecutionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 帖子提交后的异步审核。
 *
 * <p><b>为什么是 {@code AFTER_COMMIT} 而不是普通 {@code @EventListener}：</b>
 * 普通监听器在事务提交<i>之前</i>触发，一旦事务回滚，审核线程可能已经在处理一条
 * 实际不存在的帖子（或者读不到它）。等提交完成再触发，语义才对得上。</p>
 *
 * <p><b>失败怎么办：</b>这里不吞异常，而是记日志后让帖子停留在 PENDING，
 * 由 {@link ModerationSweeper} 定时重试。宁可晚一点，也不能把用户内容丢掉。</p>
 */
@Slf4j
@Component
public class PostAuditListener {

    private final PostService postService;

    public PostAuditListener(PostService postService) {
        this.postService = postService;
    }

    @Async("moderationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPostSubmitted(PostSubmittedEvent event) {
        try {
            postService.auditPendingPost(event.postId());
        } catch (RejectedExecutionException ex) {
            // 线程池满：帖子仍是 PENDING，交给 sweeper
            log.warn("审核任务被拒绝，等待补偿扫描 postId={}", event.postId());
        } catch (Exception ex) {
            log.error("异步审核失败，保持 PENDING 等待重试 postId={}", event.postId(), ex);
        }
    }
}
