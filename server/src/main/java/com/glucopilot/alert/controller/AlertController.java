package com.glucopilot.alert.controller;

import com.glucopilot.alert.dto.AlertVO;
import com.glucopilot.alert.service.AlertService;
import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.security.UserContext;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 患者端健康预警接口。
 *
 * <p>对应 {@code docs/api.md} 第 6 节：{@code GET /alerts}、{@code POST /alerts/{id}/read}。</p>
 */
@Validated
@RestController
@RequestMapping("/api/v1/alerts")
public class AlertController {

    private final AlertService alertService;

    public AlertController(AlertService alertService) {
        this.alertService = alertService;
    }

    /**
     * 分页查询当前患者的预警，按时间倒序。
     *
     * @param status 状态筛选：NEW / READ / HANDLED，为空表示全部
     * @param page   页码，从 1 开始
     * @param size   每页条数
     * @return 分页预警
     */
    @GetMapping
    public ApiResponse<PageResult<AlertVO>> list(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码最小为 1") int page,
            @RequestParam(defaultValue = "10")
            @Min(value = 1, message = "每页至少 1 条")
            @Max(value = 100, message = "每页最多 100 条") int size) {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(alertService.list(patientId, status, page, size));
    }

    /**
     * 将指定预警标记为已读，服务层会校验该预警是否属于当前患者。
     *
     * @param id 预警 ID
     * @return 空响应
     */
    @PostMapping("/{id}/read")
    public ApiResponse<Void> markRead(@PathVariable Long id) {
        Long patientId = UserContext.requirePatientId();
        alertService.markRead(id, patientId);
        return ApiResponse.ok();
    }
}
