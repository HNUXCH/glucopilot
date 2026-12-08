package com.glucopilot.community.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.glucopilot.community.entity.Post;
import com.glucopilot.community.mapper.PostMapper;
import java.time.LocalDateTime;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 审核补偿扫描：把「卡在 PENDING 太久」的帖子重新送审。
 *
 * <p>异步审核是「最多一次」投递：线程池拒绝、进程在审核途中重启、
 * 模型服务超时，都会让帖子停在 PENDING。没有补偿的话，用户看到的就是
 * 「发了但永远不出现」——这是异步化最容易留下的坑。</p>
 *
 * <p>扫描本身很便宜（一条按状态 + 时间的索引查询，每批 20 条），
 * 并且 {@code auditPendingPost} 内部会再校验状态，重复执行是安全的。</p>
 */
@Slf4j
@Component
public class ModerationSweeper {

    /** 超过这个时长还没审完，认为投递丢了 */
    private static final int STALE_MINUTES = 2;
    private static final int BATCH_SIZE = 20;

    private final PostMapper postMapper;
    private final PostService postService;

    public ModerationSweeper(PostMapper postMapper, PostService postService) {
        this.postMapper = postMapper;
        this.postService = postService;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void sweep() {
        LocalDateTime deadline = LocalDateTime.now().minusMinutes(STALE_MINUTES);
        List<Post> stale;
        try {
            stale = postMapper.selectList(new LambdaQueryWrapper<Post>()
                    .eq(Post::getStatus, PostService.STATUS_PENDING)
                    .lt(Post::getCreatedAt, deadline)
                    .orderByAsc(Post::getId)
                    .last("LIMIT " + BATCH_SIZE));
        } catch (Exception ex) {
            log.warn("审核补偿扫描失败: {}", ex.getMessage());
            return;
        }
        if (stale.isEmpty()) {
            return;
        }
        log.warn("发现 {} 条滞留 PENDING 的帖子，重新送审", stale.size());
        for (Post post : stale) {
            try {
                postService.auditPendingPost(post.getId());
            } catch (Exception ex) {
                log.error("补偿审核失败 postId={}", post.getId(), ex);
            }
        }
    }
}
