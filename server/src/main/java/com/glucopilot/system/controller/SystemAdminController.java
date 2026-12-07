package com.glucopilot.system.controller;

import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.exception.BizException;
import com.glucopilot.system.dto.ConfigItemVO;
import com.glucopilot.system.dto.ConfigUpdateReq;
import com.glucopilot.system.entity.AppConfig;
import com.glucopilot.system.entity.AuditLog;
import com.glucopilot.system.service.AppConfigService;
import com.glucopilot.system.service.AuditLogService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营端系统管理接口：审计日志与热配置。
 *
 * <p>对应 {@code docs/api.md} 第 8.8 节。安全由
 * {@code SecurityConfig} 中 {@code /api/v1/admin/**} 的 ADMIN 角色规则统一约束。</p>
 */
@Validated
@RestController
@RequestMapping("/api/v1/admin")
public class SystemAdminController {

    private final AuditLogService auditLogService;
    private final AppConfigService appConfigService;

    public SystemAdminController(AuditLogService auditLogService, AppConfigService appConfigService) {
        this.auditLogService = auditLogService;
        this.appConfigService = appConfigService;
    }

    /**
     * 分页查询运营操作审计日志。
     *
     * @param page    页码，从 1 开始
     * @param size    每页条数
     * @param keyword 关键字，匹配操作、资源、操作人、详情
     * @return 审计日志分页
     */
    @GetMapping("/audit-logs")
    public ApiResponse<PageResult<AuditLog>> auditLogs(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码最小为 1") int page,
            @RequestParam(defaultValue = "10")
            @Min(value = 1, message = "每页至少 1 条")
            @Max(value = 100, message = "每页最多 100 条") int size,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(auditLogService.page(page, size, keyword));
    }

    /**
     * 查询全部系统配置项。
     *
     * @return 配置列表
     */
    @GetMapping("/config")
    public ApiResponse<List<ConfigItemVO>> config() {
        List<ConfigItemVO> items = appConfigService.listAll().stream()
                .map(this::toVO)
                .toList();
        return ApiResponse.ok(items);
    }

    /**
     * 更新单个配置项；不存在时由服务层自动创建，便于灰度新增开关。
     *
     * @param key 配置键
     * @param req 新值
     * @return 空响应
     */
    @PutMapping("/config/{key}")
    public ApiResponse<Void> updateConfig(@PathVariable String key, @Valid @RequestBody ConfigUpdateReq req) {
        if (key.length() > 64) {
            throw new BizException(ErrorCode.BAD_REQUEST, "配置键长度不能超过 64 个字符");
        }
        appConfigService.update(key, req.value());
        auditLogService.record("CONFIG_UPDATE", "app_config", "更新系统配置项 " + key);
        return ApiResponse.ok();
    }

    private ConfigItemVO toVO(AppConfig config) {
        return new ConfigItemVO(config.getConfigKey(), config.getConfigValue(), config.getDescription());
    }
}
