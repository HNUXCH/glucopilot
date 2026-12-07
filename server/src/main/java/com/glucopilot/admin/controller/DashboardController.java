package com.glucopilot.admin.controller;

import com.glucopilot.admin.dto.BucketCountVO;
import com.glucopilot.admin.dto.DashboardOverviewVO;
import com.glucopilot.admin.dto.StatusCountVO;
import com.glucopilot.admin.dto.TopAbnormalPatientVO;
import com.glucopilot.admin.dto.TrendPointVO;
import com.glucopilot.admin.service.DashboardService;
import com.glucopilot.common.api.ApiResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营端数据看板接口。
 *
 * <p>对应 {@code docs/api.md} 第 8.1 节。{@code /api/v1/admin/**} 的 ADMIN 鉴权
 * 由 {@code SecurityConfig} 统一处理。</p>
 */
@Validated
@RestController
@RequestMapping("/api/v1/admin/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    /**
     * 核心指标概览。
     *
     * @return 患者、设备、记录、帖子、AI 对话及异常率指标
     */
    @GetMapping("/overview")
    public ApiResponse<DashboardOverviewVO> overview() {
        return ApiResponse.ok(dashboardService.overview());
    }

    /**
     * 多指标按天趋势。
     *
     * @param days 统计天数，默认 30
     * @return 按日期升序的趋势点
     */
    @GetMapping("/trend")
    public ApiResponse<List<TrendPointVO>> trend(
            @RequestParam(defaultValue = "30")
            @Min(value = 1, message = "统计天数最小为 1")
            @Max(value = 365, message = "统计天数最大为 365") int days) {
        return ApiResponse.ok(dashboardService.trend(days));
    }

    /**
     * 血糖三档分布。
     *
     * @param days 统计天数，默认 7
     * @return 低血糖 / 达标 / 高血糖计数
     */
    @GetMapping("/glucose-distribution")
    public ApiResponse<List<BucketCountVO>> glucoseDistribution(
            @RequestParam(defaultValue = "7")
            @Min(value = 1, message = "统计天数最小为 1")
            @Max(value = 365, message = "统计天数最大为 365") int days) {
        return ApiResponse.ok(dashboardService.glucoseDistribution(days));
    }

    /**
     * 设备状态分布。
     *
     * @return 各状态设备数
     */
    @GetMapping("/device-status")
    public ApiResponse<List<StatusCountVO>> deviceStatus() {
        return ApiResponse.ok(dashboardService.deviceStatus());
    }

    /**
     * 异常血糖高发患者 TOP N。
     *
     * @param limit 返回条数，默认 5
     * @return 按异常次数降序的患者列表
     */
    @GetMapping("/top-abnormal-patients")
    public ApiResponse<List<TopAbnormalPatientVO>> topAbnormalPatients(
            @RequestParam(defaultValue = "5")
            @Min(value = 1, message = "返回条数最小为 1")
            @Max(value = 50, message = "返回条数最大为 50") int limit) {
        return ApiResponse.ok(dashboardService.topAbnormalPatients(limit));
    }

    /**
     * 手动刷新看板缓存（运营端「刷新数据」按钮）。
     *
     * @return 空响应
     */
    @PostMapping("/refresh")
    public ApiResponse<Void> refresh() {
        dashboardService.refresh();
        return ApiResponse.ok();
    }
}
