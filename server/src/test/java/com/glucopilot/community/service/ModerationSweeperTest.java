package com.glucopilot.community.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.glucopilot.community.entity.Post;
import com.glucopilot.community.mapper.PostMapper;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 审核补偿扫描的单元测试。
 *
 * <p>这条链路是整个异步改造里唯一的「兜底」：只要它失效，用户就会看到
 * 「发了但永远不出现」。所以单独测一下——不回扫会把帖子永久卡住，
 * 过度回扫则会重复审核。</p>
 */
class ModerationSweeperTest {

    private final PostMapper postMapper = mock(PostMapper.class);
    private final PostService postService = mock(PostService.class);
    private final ModerationSweeper sweeper = new ModerationSweeper(postMapper, postService);

    private Post post(long id) {
        Post post = new Post();
        post.setId(id);
        post.setStatus(PostService.STATUS_PENDING);
        return post;
    }

    @Test
    @DisplayName("扫描到的滞留帖子会被重新送审")
    void reAuditsStalePosts() {
        when(postMapper.selectList(any())).thenReturn(List.of(post(7L), post(8L)));

        sweeper.sweep();

        verify(postService).auditPendingPost(7L);
        verify(postService).auditPendingPost(8L);
    }

    @Test
    @DisplayName("没有滞留帖子时不触发任何审核")
    void doesNothingWhenQueueEmpty() {
        when(postMapper.selectList(any())).thenReturn(List.of());

        sweeper.sweep();

        verify(postService, never()).auditPendingPost(any());
    }

    @Test
    @DisplayName("每条帖子只送审一次，不重复触发")
    void auditsEachPostExactlyOnce() {
        when(postMapper.selectList(any())).thenReturn(List.of(post(11L), post(12L), post(13L)));

        sweeper.sweep();

        verify(postService, times(1)).auditPendingPost(11L);
        verify(postService, times(1)).auditPendingPost(12L);
        verify(postService, times(1)).auditPendingPost(13L);
        verify(postService, times(3)).auditPendingPost(any());
    }    @Test
    @DisplayName("单条审核抛异常不影响其余帖子")
    void continuesAfterSingleFailure() {
        when(postMapper.selectList(any())).thenReturn(List.of(post(1L), post(2L)));
        doThrow(new IllegalStateException("boom")).when(postService).auditPendingPost(1L);

        sweeper.sweep();

        verify(postService).auditPendingPost(1L);
        verify(postService).auditPendingPost(2L);
    }}
