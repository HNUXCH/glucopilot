package com.glucopilot.glucose.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 血糖模块的请求 / 响应对象。
 */
public final class GlucoseDtos {

    private GlucoseDtos() {
    }

    public record ReadingVO(
            Long id,
            BigDecimal value,
            LocalDateTime measuredAt,
            String period,
            String level,
            String source,
            String note
    ) {
    }

    public record ReadingCreateReq(
            @NotNull(message = "血糖值不能为空")
            @DecimalMin(value = "1.0", message = "血糖值不能低于 1.0 mmol/L")
            @DecimalMax(value = "40.0", message = "血糖值不能高于 40.0 mmol/L")
            BigDecimal value,
            LocalDateTime measuredAt,
            String period,
            String note
    ) {
    }

    /**
     * 血糖综合指标。
     *
     * <ul>
     *   <li>{@code tir} 目标范围内时间占比（3.9~10.0 mmol/L），国际共识目标 &gt; 70%</li>
     *   <li>{@code gmi} 血糖管理指标，由平均血糖换算的「等效 HbA1c」</li>
     *   <li>{@code cv} 变异系数，衡量波动性，目标 &lt; 36%</li>
     * </ul>
     */
    public record SummaryVO(
            int days,
            int count,
            Double avg,
            Double fastingAvg,
            Double postprandialAvg,
            Double max,
            Double min,
            Double sd,
            Double cv,
            Double tir,
            Double tbr,
            Double tar,
            Double gmi,
            int score,
            String scoreLevel
    ) {
    }

    public record TrendPointVO(
            String date,
            Double avg,
            Double fasting,
            Double postprandial,
            Double min,
            Double max,
            Integer count
    ) {
    }

    public record HourPointVO(
            int hour,
            Double avg,
            Integer count,
            Double highRate
    ) {
    }

    public record PeriodStatVO(
            String period,
            Double avg,
            Integer count,
            Double inRangeRate
    ) {
    }

    public record ReportVO(
            String type,
            String start,
            String end,
            SummaryVO summary,
            List<String> highlights,
            List<String> risks,
            List<String> suggestions,
            String generatedBy
    ) {
    }

    public record ForecastPointVO(
            String ts,
            Double value,
            Double lower,
            Double upper
    ) {
    }

    public record ForecastVO(
            String generatedAt,
            String model,
            List<ForecastPointVO> points,
            Double riskOfHypo,
            Double riskOfHyper
    ) {
    }

    /** 患者个性化目标血糖区间。 */
    public record TargetRange(BigDecimal low, BigDecimal high) {
    }
}
