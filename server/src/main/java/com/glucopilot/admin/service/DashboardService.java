package com.glucopilot.admin.service;

import com.glucopilot.admin.dto.BucketCountVO;
import com.glucopilot.admin.dto.DashboardOverviewVO;
import com.glucopilot.admin.dto.StatusCountVO;
import com.glucopilot.admin.dto.TopAbnormalPatientVO;
import com.glucopilot.admin.dto.TrendPointVO;
import com.glucopilot.admin.mapper.DashboardMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * 运营看板聚合服务。
 *
 * <p>数据全部来自 {@link DashboardMapper} 的聚合 SQL。查询结果按天补齐缺失日期，
 * 保证前端折线图 X 轴连续。看板数据允许分钟级延迟，因此统一使用
 * {@code @Cacheable}（Caffeine / Redis，TTL 由 profile 配置决定）；
 * {@link #refresh()} 通过 {@code @CacheEvict} 主动失效全部看板缓存。</p>
 */
@Slf4j
@Service
public class DashboardService {

    /** 看板统一缓存名，便于一次性清理。 */
    private static final String CACHE_NAME = "adminDashboard";

    /** overview 中异常率与 TIR 的统计窗口。 */
    private static final int OVERVIEW_WINDOW_DAYS = 7;

    /** TOP 异常患者默认统计窗口。 */
    private static final int TOP_ABNORMAL_WINDOW_DAYS = 7;

    private static final int MAX_TREND_DAYS = 365;

    private final DashboardMapper dashboardMapper;

    public DashboardService(DashboardMapper dashboardMapper) {
        this.dashboardMapper = dashboardMapper;
    }

    /**
     * 核心指标概览。
     *
     * <p>{@code abnormalRate} 与 {@code tirAvg} 取最近 7 天血糖数据：
     * 单日样本量太小，容易受个别测量值影响。</p>
     *
     * @return 概览指标
     */
    @Cacheable(cacheNames = CACHE_NAME, key = "'overview'")
    public DashboardOverviewVO overview() {
        LocalDate today = LocalDate.now();
        LocalDateTime todayStart = today.atStartOfDay();
        LocalDateTime windowStart = today.minusDays(OVERVIEW_WINDOW_DAYS - 1L).atStartOfDay();

        long patientTotal = dashboardMapper.patientTotal();
        long patientNewToday = dashboardMapper.patientNewSince(todayStart);
        long deviceTotal = dashboardMapper.deviceTotal();
        long deviceOnline = dashboardMapper.deviceOnline();
        long deviceFault = dashboardMapper.deviceFault();
        long readingToday = dashboardMapper.readingCountSince(todayStart);
        long postPending = dashboardMapper.postPendingCount();
        long aiChatToday = dashboardMapper.aiChatCountSince(todayStart);

        Map<String, Object> distribution = dashboardMapper.glucoseDistribution(windowStart);
        long low = toLong(value(distribution, "low_cnt", "lowcnt"));
        long inRange = toLong(value(distribution, "in_range_cnt", "inrangecnt"));
        long high = toLong(value(distribution, "high_cnt", "highcnt"));
        long totalReadings = low + inRange + high;
        double abnormalRate = totalReadings == 0 ? 0.0 : round((low + high) / (double) totalReadings);

        Double avgTir = dashboardMapper.avgTir(windowStart);
        double tirAvg = avgTir == null ? 0.0 : round(avgTir);

        return new DashboardOverviewVO(patientTotal, patientNewToday, deviceTotal, deviceOnline, deviceFault,
                readingToday, postPending, aiChatToday, abnormalRate, tirAvg);
    }

    /**
     * 多指标按天趋势。缺失日期补 0，保证返回条数恰好等于 {@code days}。
     *
     * @param days 统计天数（含今天），范围 1~365
     * @return 按日期升序的趋势点
     */
    @Cacheable(cacheNames = CACHE_NAME, key = "'trend:' + #days")
    public List<TrendPointVO> trend(int days) {
        int safeDays = clamp(days, 1, MAX_TREND_DAYS);
        LocalDate end = LocalDate.now();
        LocalDate start = end.minusDays(safeDays - 1L);
        LocalDateTime from = start.atStartOfDay();

        // long[4] 依次存放 patients / readings / alerts / aiChats
        Map<LocalDate, long[]> counters = new HashMap<>();
        mergeTrend(counters, dashboardMapper.patientTrend(from), 0);
        mergeTrend(counters, dashboardMapper.readingTrend(from), 1);
        mergeTrend(counters, dashboardMapper.alertTrend(from), 2);
        mergeTrend(counters, dashboardMapper.aiChatTrend(from), 3);

        List<TrendPointVO> result = new ArrayList<>(safeDays);
        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            long[] counter = counters.getOrDefault(date, new long[4]);
            result.add(new TrendPointVO(date, counter[0], counter[1], counter[2], counter[3]));
        }
        return result;
    }

    /**
     * 血糖三档分布。
     *
     * @param days 统计天数（含今天），范围 1~365
     * @return 固定三个分桶，计数可能为 0
     */
    @Cacheable(cacheNames = CACHE_NAME, key = "'glucose:' + #days")
    public List<BucketCountVO> glucoseDistribution(int days) {
        int safeDays = clamp(days, 1, MAX_TREND_DAYS);
        LocalDateTime from = LocalDate.now().minusDays(safeDays - 1L).atStartOfDay();

        Map<String, Object> row = dashboardMapper.glucoseDistribution(from);
        long low = toLong(value(row, "low_cnt", "lowcnt"));
        long inRange = toLong(value(row, "in_range_cnt", "inrangecnt"));
        long high = toLong(value(row, "high_cnt", "highcnt"));

        return List.of(
                new BucketCountVO("<3.9", low),
                new BucketCountVO("3.9-10.0", inRange),
                new BucketCountVO(">10.0", high));
    }

    /**
     * 设备状态分布。
     *
     * @return 各状态设备数，按状态名称升序
     */
    @Cacheable(cacheNames = CACHE_NAME, key = "'device-status'")
    public List<StatusCountVO> deviceStatus() {
        List<Map<String, Object>> rows = dashboardMapper.deviceStatusDistribution();
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        return rows.stream()
                .map(row -> new StatusCountVO(text(value(row, "status")), toLong(value(row, "cnt", "count"))))
                .toList();
    }

    /**
     * 异常血糖高发患者 TOP N（最近 7 天）。
     *
     * @param limit 返回条数，范围 1~50
     * @return 按异常次数降序的患者列表
     */
    @Cacheable(cacheNames = CACHE_NAME, key = "'top-abnormal:' + #limit")
    public List<TopAbnormalPatientVO> topAbnormalPatients(int limit) {
        int safeLimit = clamp(limit, 1, 50);
        LocalDateTime from = LocalDate.now().minusDays(TOP_ABNORMAL_WINDOW_DAYS - 1L).atStartOfDay();

        List<Map<String, Object>> rows = dashboardMapper.topAbnormalPatients(from, safeLimit);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        return rows.stream()
                .map(row -> new TopAbnormalPatientVO(
                        toLong(value(row, "patient_id", "patientid")),
                        text(value(row, "nickname")),
                        toLong(value(row, "abnormal_cnt", "abnormalcnt")),
                        round(toDouble(value(row, "tir")))))
                .toList();
    }

    /**
     * 清空全部看板缓存，供运营端「刷新数据」使用。
     */
    @CacheEvict(cacheNames = CACHE_NAME, allEntries = true)
    public void refresh() {
        log.info("运营看板缓存已清空");
    }

    /**
     * 把「按天聚合」查询结果合并进计数器。
     */
    private static void mergeTrend(Map<LocalDate, long[]> counters, List<Map<String, Object>> rows, int index) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        for (Map<String, Object> row : rows) {
            LocalDate date = toLocalDate(value(row, "stat_day", "statday", "day"));
            if (date == null) {
                continue;
            }
            long count = toLong(value(row, "cnt", "count"));
            counters.computeIfAbsent(date, key -> new long[4])[index] += count;
        }
    }

    /**
     * 读取 Map 结果中的列值。H2 的列名可能大写、MySQL 可能小写并带下划线，
     * 这里统一忽略大小写与下划线后匹配，保证两种方言都能取到值。
     */
    private static Object value(Map<String, Object> row, String... names) {
        if (row == null) {
            return null;
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            String key = normalize(entry.getKey());
            for (String name : names) {
                if (key.equals(normalize(name))) {
                    return entry.getValue();
                }
            }
        }
        return null;
    }

    /**
     * 兼容 H2 / MySQL 对 {@code CAST(timestamp AS DATE)} 的不同返回类型：
     * 可能是 {@link LocalDate}、{@link java.sql.Date}、{@link java.sql.Timestamp}
     * 甚至 {@link java.sql.Timestamp} 的父类型 {@link java.util.Date}。
     */
    private static LocalDate toLocalDate(Object value) {
        if (value instanceof LocalDate localDate) {
            return localDate;
        }
        if (value instanceof java.sql.Date sqlDate) {
            return sqlDate.toLocalDate();
        }
        if (value instanceof java.sql.Timestamp timestamp) {
            return timestamp.toLocalDateTime().toLocalDate();
        }
        if (value instanceof LocalDateTime dateTime) {
            return dateTime.toLocalDate();
        }
        if (value instanceof java.util.Date date) {
            return date.toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDate();
        }
        if (value instanceof CharSequence text) {
            String dateText = text.toString().trim();
            if (dateText.length() >= 10) {
                try {
                    return LocalDate.parse(dateText.substring(0, 10));
                } catch (DateTimeParseException ignored) {
                    // 非日期格式，交由调用方跳过该行
                }
            }
        }
        return null;
    }

    private static long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private static double toDouble(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null) {
            return 0.0;
        }
        try {
            return Double.parseDouble(value.toString());
        } catch (NumberFormatException ex) {
            return 0.0;
        }
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static double round(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0.0;
        }
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }

    private static int clamp(int value, int min, int max) {
        return Math.min(Math.max(value, min), max);
    }

    private static String normalize(String key) {
        return key == null ? "" : key.replace("_", "").toLowerCase(Locale.ROOT);
    }
}
