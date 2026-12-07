package com.glucopilot.glucose.controller;

import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.security.UserContext;
import com.glucopilot.glucose.dto.GlucoseDtos;
import com.glucopilot.glucose.service.GlucoseAnalyticsService;
import com.glucopilot.glucose.service.GlucoseService;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 患者端血糖接口。
 */
@RestController
@RequestMapping("/api/v1/glucose")
public class GlucoseController {

    private final GlucoseService glucoseService;
    private final GlucoseAnalyticsService analyticsService;

    public GlucoseController(GlucoseService glucoseService, GlucoseAnalyticsService analyticsService) {
        this.glucoseService = glucoseService;
        this.analyticsService = analyticsService;
    }

    @GetMapping("/readings")
    public ApiResponse<PageResult<GlucoseDtos.ReadingVO>> readings(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(required = false) String period,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(glucoseService.page(patientId, from, to, period, page, Math.min(size, 100)));
    }

    @PostMapping("/readings")
    public ApiResponse<GlucoseDtos.ReadingVO> create(@Valid @RequestBody GlucoseDtos.ReadingCreateReq req) {
        return ApiResponse.ok(glucoseService.create(UserContext.requirePatientId(), req));
    }

    @DeleteMapping("/readings/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        glucoseService.delete(UserContext.requirePatientId(), id);
        return ApiResponse.ok();
    }

    @GetMapping("/latest")
    public ApiResponse<GlucoseDtos.ReadingVO> latest() {
        return ApiResponse.ok(glucoseService.latest(UserContext.requirePatientId()));
    }

    @GetMapping("/summary")
    public ApiResponse<GlucoseDtos.SummaryVO> summary(@RequestParam(defaultValue = "7") int days) {
        return ApiResponse.ok(analyticsService.summary(UserContext.requirePatientId(), clampDays(days)));
    }

    @GetMapping("/trend")
    public ApiResponse<List<GlucoseDtos.TrendPointVO>> trend(@RequestParam(defaultValue = "30") int days) {
        return ApiResponse.ok(analyticsService.trend(UserContext.requirePatientId(), clampDays(days)));
    }

    @GetMapping("/hourly-distribution")
    public ApiResponse<List<GlucoseDtos.HourPointVO>> hourly(@RequestParam(defaultValue = "30") int days) {
        return ApiResponse.ok(analyticsService.hourly(UserContext.requirePatientId(), clampDays(days)));
    }

    @GetMapping("/period-distribution")
    public ApiResponse<List<GlucoseDtos.PeriodStatVO>> periodDistribution(@RequestParam(defaultValue = "30") int days) {
        return ApiResponse.ok(analyticsService.periodStats(UserContext.requirePatientId(), clampDays(days)));
    }

    @GetMapping("/report")
    public ApiResponse<GlucoseDtos.ReportVO> report(@RequestParam(defaultValue = "WEEK") String type) {
        return ApiResponse.ok(analyticsService.report(UserContext.requirePatientId(), type));
    }

    @PostMapping("/forecast")
    public ApiResponse<GlucoseDtos.ForecastVO> forecast(@RequestParam(defaultValue = "120") int hours) {
        return ApiResponse.ok(glucoseService.forecast(UserContext.requirePatientId(), Math.min(hours, 240)));
    }

    private int clampDays(int days) {
        if (days <= 0) {
            return 7;
        }
        return Math.min(days, 90);
    }
}
