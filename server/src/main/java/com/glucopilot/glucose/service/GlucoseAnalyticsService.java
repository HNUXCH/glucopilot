package com.glucopilot.glucose.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.glucopilot.common.util.RowMaps;
import com.glucopilot.glucose.dto.GlucoseDtos;
import com.glucopilot.glucose.entity.GlucoseReading;
import com.glucopilot.glucose.mapper.GlucoseReadingMapper;
import com.glucopilot.patient.entity.Patient;
import com.glucopilot.patient.mapper.PatientMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 血糖指标计算引擎。
 *
 * <h2>指标体系（参照《中国持续葡萄糖监测临床应用指南》与国际共识）</h2>
 * <ul>
 *   <li><b>TIR</b>（Time In Range）：3.9~10.0 mmol/L 时间占比，T2DM 目标 &gt; 70%</li>
 *   <li><b>TBR</b>（Time Below Range）：&lt; 3.9 占比，目标 &lt; 4%</li>
 *   <li><b>TAR</b>（Time Above Range）：&gt; 10.0 占比，目标 &lt; 25%</li>
 *   <li><b>GMI</b> = 3.31 + 0.02392 × 平均血糖(mg/dL)，可理解为「等效糖化血红蛋白」</li>
 *   <li><b>CV</b> = 标准差 / 平均值，目标 &lt; 36%，衡量血糖波动性</li>
 * </ul>
 *
 * <p>综合评分 = 0.6×TIR + 0.25×波动分 + 0.15×低血糖分，输出 0~100 便于患者理解。</p>
 */
@Slf4j
@Service
public class GlucoseAnalyticsService {

    /** 国际共识目标区间 */
    private static final BigDecimal DEFAULT_LOW = new BigDecimal("3.9");
    private static final BigDecimal DEFAULT_HIGH = new BigDecimal("10.0");
    /** 换算 mg/dL 的系数 */
    private static final double MMOL_TO_MGDL = 18.0;

    private final GlucoseReadingMapper readingMapper;
    private final PatientMapper patientMapper;

    public GlucoseAnalyticsService(GlucoseReadingMapper readingMapper, PatientMapper patientMapper) {
        this.readingMapper = readingMapper;
        this.patientMapper = patientMapper;
    }

    // ============================ 指标统计 ============================

    public GlucoseDtos.SummaryVO summary(Long patientId, int days) {
        LocalDateTime to = LocalDateTime.now();
        LocalDateTime from = to.minusDays(days);
        return summaryBetween(patientId, from, to, days);
    }

    public GlucoseDtos.SummaryVO summaryBetween(Long patientId, LocalDateTime from, LocalDateTime to, int days) {
        List<BigDecimal> values = readingMapper.selectValues(patientId, from, to).stream()
                .filter(java.util.Objects::nonNull).toList();

        return buildSummary(values, days, fastingAvg(patientId, from, to), postprandialAvg(patientId, from, to));
    }

    /**
     * 由一组血糖值计算综合指标。患者端与运营端（全平台）共用同一套计算口径，
     * 保证「我自己的 TIR」和「全平台 TIR」是可比的。
     */
    private GlucoseDtos.SummaryVO buildSummary(List<BigDecimal> values, int days,
                                               Double fastingAvg, Double postprandialAvg) {
        if (values.isEmpty()) {
            return new GlucoseDtos.SummaryVO(days, 0, null, null, null, null, null, null, null,
                    null, null, null, null, 0, "NO_DATA");
        }

        double sum = 0;
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (BigDecimal v : values) {
            double d = v.doubleValue();
            sum += d;
            min = Math.min(min, d);
            max = Math.max(max, d);
        }
        int n = values.size();
        double avg = sum / n;

        double variance = 0;
        int low = 0;
        int inRange = 0;
        int high = 0;
        for (BigDecimal v : values) {
            double d = v.doubleValue();
            variance += (d - avg) * (d - avg);
            if (d < 3.9) {
                low++;
            } else if (d <= 10.0) {
                inRange++;
            } else {
                high++;
            }
        }
        double sd = n > 1 ? Math.sqrt(variance / (n - 1)) : 0;
        double cv = avg > 0 ? sd / avg : 0;
        double tir = (double) inRange / n;
        double tbr = (double) low / n;
        double tar = (double) high / n;
        double gmi = 3.31 + 0.02392 * (avg * MMOL_TO_MGDL);

        int score = computeScore(tir, cv, tbr);

        return new GlucoseDtos.SummaryVO(
                days, n,
                round(avg),
                fastingAvg == null ? null : round(fastingAvg),
                postprandialAvg == null ? null : round(postprandialAvg),
                round(max), round(min), round(sd), round(cv),
                round(tir), round(tbr), round(tar), round(gmi),
                score, scoreLevel(score));
    }

    // ==================================================================
    // 运营端：全平台（跨患者）指标
    //
    // 与患者端的区别只有「数据范围」：无 patient_id 过滤。
    // 计算口径（TIR/GMI/CV/评分公式）完全复用，保证两端数字语义一致。
    // ==================================================================

    public GlucoseDtos.SummaryVO platformSummary(int days) {
        LocalDateTime to = LocalDateTime.now();
        LocalDateTime from = to.minusDays(days);
        List<BigDecimal> values = readingMapper.selectAllValues(from, to).stream()
                .filter(java.util.Objects::nonNull).toList();
        return buildSummary(values, days,
                platformPeriodAvg(from, to, "FASTING"),
                platformPostprandialAvg(from, to));
    }

    /** 窗口内有血糖记录的患者数（运营端「覆盖患者」口径）。 */
    public long platformCoveredPatients(int days) {
        LocalDateTime to = LocalDateTime.now();
        return readingMapper.countDistinctPatients(to.minusDays(days), to);
    }

    public List<GlucoseDtos.TrendPointVO> platformTrend(int days) {
        LocalDateTime to = LocalDateTime.now();
        LocalDateTime from = to.minusDays(days).toLocalDate().atStartOfDay();
        List<GlucoseDtos.TrendPointVO> result = new ArrayList<>();
        for (Map<String, Object> row : readingMapper.aggregateAllByDay(from, to)) {
            LocalDate date = RowMaps.date(row, "stat_day");
            result.add(new GlucoseDtos.TrendPointVO(
                    date == null ? null : date.toString(),
                    nullableRound(row, "avg_value"),
                    nullableRound(row, "fasting_avg"),
                    nullableRound(row, "pp_avg"),
                    nullableRound(row, "min_value"),
                    nullableRound(row, "max_value"),
                    RowMaps.integer(row, "cnt", 0)));
        }
        return result;
    }

    public List<GlucoseDtos.HourPointVO> platformHourly(int days) {
        LocalDateTime to = LocalDateTime.now();
        LocalDateTime from = to.minusDays(days);
        Map<Integer, GlucoseDtos.HourPointVO> byHour = new LinkedHashMap<>();
        for (Map<String, Object> row : readingMapper.aggregateAllByHour(from, to)) {
            int hour = RowMaps.integer(row, "hour_of_day", 0);
            int cnt = RowMaps.integer(row, "cnt", 0);
            int highCnt = RowMaps.integer(row, "high_cnt", 0);
            double highRate = cnt > 0 ? round(highCnt / (double) cnt) : 0D;
            byHour.put(hour, new GlucoseDtos.HourPointVO(hour, nullableRound(row, "avg_value"), cnt, highRate));
        }
        List<GlucoseDtos.HourPointVO> result = new ArrayList<>(24);
        for (int h = 0; h < 24; h++) {
            result.add(byHour.getOrDefault(h, new GlucoseDtos.HourPointVO(h, null, 0, 0D)));
        }
        return result;
    }

    public List<GlucoseDtos.PeriodStatVO> platformPeriodStats(int days) {
        LocalDateTime to = LocalDateTime.now();
        LocalDateTime from = to.minusDays(days);
        List<GlucoseDtos.PeriodStatVO> result = new ArrayList<>();
        for (Map<String, Object> row : readingMapper.aggregateAllByPeriod(from, to)) {
            int cnt = RowMaps.integer(row, "cnt", 0);
            int inRange = RowMaps.integer(row, "in_range_cnt", 0);
            double inRangeRate = cnt > 0 ? round(inRange / (double) cnt) : 0D;
            result.add(new GlucoseDtos.PeriodStatVO(
                    RowMaps.str(row, "period", "RANDOM"),
                    nullableRound(row, "avg_value"), cnt, inRangeRate));
        }
        return result;
    }

    private Double platformPeriodAvg(LocalDateTime from, LocalDateTime to, String period) {
        List<BigDecimal> list = readingMapper.selectAllValuesByPeriod(period, from, to);
        if (list.isEmpty()) {
            return null;
        }
        return list.stream().mapToDouble(BigDecimal::doubleValue).average().orElse(0);
    }

    private Double platformPostprandialAvg(LocalDateTime from, LocalDateTime to) {
        int cnt = 0;
        double sum = 0;
        for (String period : new String[]{"BREAKFAST_2H", "LUNCH_2H", "DINNER_2H"}) {
            Double avg = platformPeriodAvg(from, to, period);
            if (avg != null) {
                sum += avg;
                cnt++;
            }
        }
        return cnt == 0 ? null : sum / cnt;
    }

    private Double fastingAvg(Long patientId, LocalDateTime from, LocalDateTime to) {
        return conditionalAvg(patientId, from, to, "FASTING");
    }

    private Double postprandialAvg(Long patientId, LocalDateTime from, LocalDateTime to) {
        Double a = conditionalAvg(patientId, from, to, "BREAKFAST_2H");
        Double b = conditionalAvg(patientId, from, to, "LUNCH_2H");
        Double c = conditionalAvg(patientId, from, to, "DINNER_2H");
        int cnt = 0;
        double sum = 0;
        for (Double d : new Double[]{a, b, c}) {
            if (d != null) {
                sum += d;
                cnt++;
            }
        }
        return cnt == 0 ? null : sum / cnt;
    }

    private Double conditionalAvg(Long patientId, LocalDateTime from, LocalDateTime to, String period) {
        List<BigDecimal> list = readingMapper.selectValuesByPeriod(patientId, period, from, to);
        if (list.isEmpty()) {
            return null;
        }
        return list.stream().mapToDouble(BigDecimal::doubleValue).average().orElse(0);
    }

    private int computeScore(double tir, double cv, double tbr) {
        double tirScore = clamp(tir * 100, 0, 100);
        // CV 0.20 及以下满分，0.50 及以上 0 分
        double cvScore = clamp((0.50 - cv) / 0.30 * 100, 0, 100);
        // 低血糖 0% 满分，10% 及以上 0 分
        double hypoScore = clamp((1 - tbr / 0.10) * 100, 0, 100);
        return (int) Math.round(0.6 * tirScore + 0.25 * cvScore + 0.15 * hypoScore);
    }

    private String scoreLevel(int score) {
        if (score >= 85) {
            return "EXCELLENT";
        }
        if (score >= 70) {
            return "GOOD";
        }
        if (score >= 55) {
            return "FAIR";
        }
        return "POOR";
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static Double round(double v) {
        return BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    // ============================ 趋势聚合 ============================

    public List<GlucoseDtos.TrendPointVO> trend(Long patientId, int days) {
        LocalDateTime to = LocalDateTime.now();
        LocalDateTime from = to.minusDays(days).toLocalDate().atStartOfDay();
        List<Map<String, Object>> rows = readingMapper.aggregateByDay(patientId, from, to);
        List<GlucoseDtos.TrendPointVO> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            LocalDate date = RowMaps.date(row, "stat_day");
            result.add(new GlucoseDtos.TrendPointVO(
                    date == null ? null : date.toString(),
                    nullableRound(row, "avg_value"),
                    nullableRound(row, "fasting_avg"),
                    nullableRound(row, "pp_avg"),
                    nullableRound(row, "min_value"),
                    nullableRound(row, "max_value"),
                    RowMaps.integer(row, "cnt", 0)));
        }
        return result;
    }

    public List<GlucoseDtos.HourPointVO> hourly(Long patientId, int days) {
        LocalDateTime to = LocalDateTime.now();
        LocalDateTime from = to.minusDays(days);
        List<Map<String, Object>> rows = readingMapper.aggregateByHour(patientId, from, to);
        Map<Integer, GlucoseDtos.HourPointVO> byHour = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            int hour = RowMaps.integer(row, "hour_of_day", 0);
            byHour.put(hour, new GlucoseDtos.HourPointVO(
                    hour, nullableRound(row, "avg_value"), RowMaps.integer(row, "cnt", 0), 0.0));
        }
        // 补齐 24 小时，缺失小时返回 null 值，便于前端画图
        List<GlucoseDtos.HourPointVO> result = new ArrayList<>(24);
        for (int h = 0; h < 24; h++) {
            result.add(byHour.getOrDefault(h, new GlucoseDtos.HourPointVO(h, null, 0, 0.0)));
        }
        return result;
    }

    public List<GlucoseDtos.PeriodStatVO> periodStats(Long patientId, int days) {
        LocalDateTime to = LocalDateTime.now();
        LocalDateTime from = to.minusDays(days);
        List<Map<String, Object>> rows = readingMapper.aggregateByPeriod(patientId, from, to);
        List<GlucoseDtos.PeriodStatVO> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            result.add(new GlucoseDtos.PeriodStatVO(
                    RowMaps.str(row, "period", "RANDOM"),
                    nullableRound(row, "avg_value"),
                    RowMaps.integer(row, "cnt", 0),
                    null));
        }
        return result;
    }

    private Double nullableRound(Map<String, Object> row, String key) {
        Object v = RowMaps.get(row, key);
        return v == null ? null : round(((Number) v).doubleValue());
    }

    // ============================ 周报 / 月报 ============================

    /**
     * 生成周期报告。指标由规则引擎产出，AI 只做润色（此处保持纯规则，保证可离线、可复现）。
     */
    public GlucoseDtos.ReportVO report(Long patientId, String type) {
        boolean week = !"MONTH".equalsIgnoreCase(type);
        int days = week ? 7 : 30;
        LocalDateTime end = LocalDateTime.now();
        LocalDateTime start = end.minusDays(days);

        GlucoseDtos.SummaryVO current = summaryBetween(patientId, start, end, days);
        GlucoseDtos.SummaryVO previous = summaryBetween(patientId, start.minusDays(days), start, days);

        List<String> highlights = new ArrayList<>();
        List<String> risks = new ArrayList<>();
        List<String> suggestions = new ArrayList<>();

        if (current.count() == 0) {
            highlights.add("本期还没有血糖记录");
            suggestions.add("建议每天至少测量 2 次血糖（空腹 + 任一次餐后 2 小时），数据越完整分析越准确");
            return new GlucoseDtos.ReportVO(week ? "WEEK" : "MONTH",
                    start.toLocalDate().toString(), end.toLocalDate().toString(),
                    current, highlights, risks, suggestions, "RULE");
        }

        if (current.avg() != null && previous.avg() != null) {
            double delta = current.avg() - previous.avg();
            if (Math.abs(delta) >= 0.3) {
                highlights.add(String.format("平均血糖较上期%s %.1f mmol/L", delta < 0 ? "下降" : "上升", Math.abs(delta)));
            } else {
                highlights.add("平均血糖与上期基本持平，整体控制稳定");
            }
        }
        if (current.tir() != null && current.tir() >= 0.70) {
            highlights.add(String.format("目标范围内时间（TIR）达到 %.0f%%，已达标（目标 > 70%%）", current.tir() * 100));
        }
        if (current.cv() != null && current.cv() < 0.36) {
            highlights.add(String.format("血糖变异系数 %.0f%%，波动控制良好", current.cv() * 100));
        }
        if (current.fastingAvg() != null && current.fastingAvg() > 7.0) {
            risks.add(String.format("空腹血糖均值 %.1f mmol/L 偏高，需关注黎明现象或夜间用药不足", current.fastingAvg()));
        }
        if (current.postprandialAvg() != null && current.postprandialAvg() > 10.0) {
            risks.add(String.format("餐后 2 小时血糖均值 %.1f mmol/L 偏高，建议调整主食结构与进餐顺序", current.postprandialAvg()));
        }
        if (current.tbr() != null && current.tbr() > 0.04) {
            risks.add(String.format("低血糖时间占比 %.0f%%（目标 < 4%%），请留意用药与运动强度", current.tbr() * 100));
            suggestions.add("随身携带 15g 快速碳水（葡萄糖片 / 果汁），出现心慌出汗时立即补充");
        }
        if (current.tir() != null && current.tir() < 0.70) {
            suggestions.add("尝试把主食的 1/3 换成杂粮或豆类，并把进餐顺序调整为「先菜后肉再主食」");
        }
        if (current.fastingAvg() != null && current.fastingAvg() > 6.1) {
            suggestions.add("晚餐后散步 20 分钟，有助于改善次日空腹血糖");
        }
        if (current.count() < days * 2) {
            suggestions.add(String.format("本期仅记录 %d 次，建议提高到每天 2~4 次以获得更可靠的结论", current.count()));
        }
        if (suggestions.isEmpty()) {
            suggestions.add("保持当前的饮食与运动节奏，继续按医嘱监测");
        }

        return new GlucoseDtos.ReportVO(week ? "WEEK" : "MONTH",
                start.toLocalDate().toString(), end.toLocalDate().toString(),
                current, highlights, risks, suggestions, "RULE");
    }

    /** 从字符串映射到血糖等级，供写入时冗余存储。 */
    public String levelOf(BigDecimal value) {
        if (value == null) {
            return "UNKNOWN";
        }
        double v = value.doubleValue();
        if (v < 3.9) {
            return "LOW";
        }
        if (v <= 10.0) {
            return "IN_RANGE";
        }
        if (v <= 13.9) {
            return "HIGH";
        }
        return "VERY_HIGH";
    }

    public GlucoseDtos.TargetRange targetRange(Long patientId) {
        Patient patient = patientMapper.selectById(patientId);
        if (patient == null || patient.getTargetLow() == null || patient.getTargetHigh() == null) {
            return new GlucoseDtos.TargetRange(DEFAULT_LOW, DEFAULT_HIGH);
        }
        return new GlucoseDtos.TargetRange(patient.getTargetLow(), patient.getTargetHigh());
    }
}
