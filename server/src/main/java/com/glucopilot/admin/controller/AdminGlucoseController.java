package com.glucopilot.admin.controller;

import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.glucose.dto.GlucoseDtos;
import com.glucopilot.glucose.service.GlucoseAnalyticsService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营端「血糖分析」接口。
 *
 * <p>为什么单独一套而不是复用 {@code /api/v1/glucose/*}：</p>
 * <ul>
 *   <li>患者域接口按「当前登录患者」过滤数据，运营账号没有患者身份，调用会被鉴权拦成 401；</li>
 *   <li>语义不同 —— 运营要看的是<b>全平台</b>分布，不是某个人的记录；</li>
 *   <li>运营端还需要「覆盖患者数」这类只有跨患者聚合才能得到的指标。</li>
 * </ul>
 *
 * <p>计算口径（TIR / GMI / CV / 综合评分）与患者端完全一致，见
 * {@link GlucoseAnalyticsService}，保证两端数字可比。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/glucose")
public class AdminGlucoseController {

    private final GlucoseAnalyticsService analyticsService;

    public AdminGlucoseController(GlucoseAnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    /** 全平台综合指标 + 覆盖患者数（字段与患者端 SummaryVO 完全一致，另加 coveredPatients）。 */
    @GetMapping("/summary")
    public ApiResponse<Map<String, Object>> summary(@RequestParam(defaultValue = "30") int days) {
        int d = clampDays(days);
        GlucoseDtos.SummaryVO vo = analyticsService.platformSummary(d);
        Map<String, Object> data = toMap(vo);
        data.put("coveredPatients", analyticsService.platformCoveredPatients(d));
        return ApiResponse.ok(data);
    }

    /** 全平台日趋势。 */
    @GetMapping("/trend")
    public ApiResponse<List<GlucoseDtos.TrendPointVO>> trend(@RequestParam(defaultValue = "30") int days) {
        return ApiResponse.ok(analyticsService.platformTrend(clampDays(days)));
    }

    /** 全平台 24 小时分布（含每小时的偏高占比）。 */
    @GetMapping("/hourly-distribution")
    public ApiResponse<List<GlucoseDtos.HourPointVO>> hourly(@RequestParam(defaultValue = "30") int days) {
        return ApiResponse.ok(analyticsService.platformHourly(clampDays(days)));
    }

    /** 全平台各测量时段统计（含达标率）。 */
    @GetMapping("/period-distribution")
    public ApiResponse<List<GlucoseDtos.PeriodStatVO>> period(@RequestParam(defaultValue = "30") int days) {
        return ApiResponse.ok(analyticsService.platformPeriodStats(clampDays(days)));
    }

    private int clampDays(int days) {
        if (days <= 0) {
            return 7;
        }
        return Math.min(days, 90);
    }

    private Map<String, Object> toMap(GlucoseDtos.SummaryVO vo) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("days", vo.days());
        map.put("count", vo.count());
        map.put("avg", vo.avg());
        map.put("fastingAvg", vo.fastingAvg());
        map.put("postprandialAvg", vo.postprandialAvg());
        map.put("max", vo.max());
        map.put("min", vo.min());
        map.put("sd", vo.sd());
        map.put("cv", vo.cv());
        map.put("tir", vo.tir());
        map.put("tbr", vo.tbr());
        map.put("tar", vo.tar());
        map.put("gmi", vo.gmi());
        map.put("score", vo.score());
        map.put("scoreLevel", vo.scoreLevel());
        return map;
    }
}
