package com.glucopilot.community.controller;

import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.security.UserContext;
import com.glucopilot.community.dto.CommunityDtos;
import com.glucopilot.community.service.PostService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 患者端 —— 糖友社区。
 *
 * <p>契约见 {@code docs/api.md} 第 4 节，统一响应 {@code ApiResponse}。
 * 所有接口都通过 {@link UserContext#requirePatientId()} 取当前患者，
 * 业务代码里不出现任何「从请求里读 patientId」的写法，避免越权。</p>
 */
@RestController
@RequestMapping("/api/v1/community")
public class CommunityController {

    private final PostService postService;

    public CommunityController(PostService postService) {
        this.postService = postService;
    }

    /**
     * 帖子列表。
     *
     * @param sort latest（默认）或 hot
     */
    @GetMapping("/posts")
    public ApiResponse<PageResult<CommunityDtos.PostVO>> listPosts(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String topic,
            @RequestParam(defaultValue = "latest") String sort) {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(postService.list(page, size, topic, sort, patientId));
    }

    /** 帖子详情（浏览量 +1）。 */
    @GetMapping("/posts/{id}")
    public ApiResponse<CommunityDtos.PostVO> getPost(@PathVariable Long id) {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(postService.detail(id, patientId));
    }

    /** 发帖：同步审核，返回帖子状态与审核理由。 */
    @PostMapping("/posts")
    public ApiResponse<CommunityDtos.PostCreateResp> createPost(
            @Valid @RequestBody CommunityDtos.PostCreateReq req) {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(postService.publish(patientId, req));
    }

    /** 点赞（幂等）。 */
    @PostMapping("/posts/{id}/like")
    public ApiResponse<CommunityDtos.LikeVO> like(@PathVariable Long id) {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(postService.like(id, patientId));
    }

    /** 评论列表（按时间正序）。 */
    @GetMapping("/posts/{id}/comments")
    public ApiResponse<PageResult<CommunityDtos.CommentVO>> listComments(
            @PathVariable Long id,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size) {
        UserContext.requirePatientId();
        return ApiResponse.ok(postService.listComments(id, page, size));
    }

    /** 发表评论。 */
    @PostMapping("/posts/{id}/comments")
    public ApiResponse<CommunityDtos.CommentVO> createComment(
            @PathVariable Long id,
            @Valid @RequestBody CommunityDtos.CommentCreateReq req) {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(postService.createComment(id, patientId, req));
    }

    /** 话题聚合（名称 + 帖子数）。 */
    @GetMapping("/topics")
    public ApiResponse<List<CommunityDtos.TopicVO>> topics() {
        UserContext.requirePatientId();
        return ApiResponse.ok(postService.topics());
    }
}
