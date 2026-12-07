package com.glucopilot.community.controller;

import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.security.UserContext;
import com.glucopilot.community.dto.CommunityDtos;
import com.glucopilot.community.service.PostService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营端 —— 内容审核。
 *
 * <p>契约见 {@code docs/api.md} 第 8.4 节。安全配置已把 {@code /api/v1/admin/**}
 * 限定为 ADMIN 域 Token，这里再显式调用 {@link UserContext#requireAdminId()} 做一层防御，
 * 保证即使将来安全规则被改错也不会漏权限。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/posts")
public class CommunityAdminController {

    private final PostService postService;

    public CommunityAdminController(PostService postService) {
        this.postService = postService;
    }

    /**
     * 帖子列表：可按状态、关键词过滤，默认包含 PENDING。
     *
     * @param status PENDING / PUBLISHED / REJECTED，为空表示全部
     */
    @GetMapping
    public ApiResponse<PageResult<CommunityDtos.PostVO>> list(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        UserContext.requireAdminId();
        return ApiResponse.ok(postService.listForAdmin(page, size, status, keyword));
    }

    /** 人工审核：通过 / 拒绝，并写入审计日志。 */
    @PostMapping("/{id}/audit")
    public ApiResponse<CommunityDtos.PostVO> audit(
            @PathVariable Long id,
            @Valid @RequestBody CommunityDtos.AuditReq req) {
        UserContext.requireAdminId();
        return ApiResponse.ok(postService.audit(id, req));
    }

    /** 逻辑删除帖子，并写入审计日志。 */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        UserContext.requireAdminId();
        postService.delete(id);
        return ApiResponse.ok();
    }
}
