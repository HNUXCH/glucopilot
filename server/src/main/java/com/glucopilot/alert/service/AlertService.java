package com.glucopilot.alert.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.glucopilot.alert.dto.AlertTypeCount;
import com.glucopilot.alert.dto.AlertVO;
import com.glucopilot.alert.entity.HealthAlert;
import com.glucopilot.alert.mapper.AlertMapper;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.exception.BizException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 健康预警服务。
 *
 * <p>负责患者端列表 / 已读，以及供规则引擎调用的预警落库。
 * 预警写入做了「同患者 + 同类型 30 分钟去重」，避免连续测量导致站内信刷屏。</p>
 */
@Slf4j
@Service
public class AlertService {

    /** 同一患者同一类型预警的去重窗口（分钟）。 */
    private static final int DEDUP_WINDOW_MINUTES = 30;

    private static final int MAX_PAGE_SIZE = 100;

    private static final int MAX_ALERT_TITLE_LENGTH = 120;

    private static final int MAX_ALERT_MESSAGE_LENGTH = 500;

    private final AlertMapper alertMapper;

    public AlertService(AlertMapper alertMapper) {
        this.alertMapper = alertMapper;
    }

    /**
     * 患者端预警分页列表，按创建时间倒序。
     *
     * @param patientId 患者 ID
     * @param status    状态筛选，为空表示全部
     * @param page      页码，从 1 开始
     * @param size      每页条数，最大 100
     * @return 分页预警视图
     */
    public PageResult<AlertVO> list(Long patientId, String status, int page, int size) {
        long current = Math.max(page, 1);
        long pageSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);

        LambdaQueryWrapper<HealthAlert> wrapper = new LambdaQueryWrapper<HealthAlert>()
                .eq(HealthAlert::getPatientId, patientId)
                .orderByDesc(HealthAlert::getCreatedAt)
                .orderByDesc(HealthAlert::getId);
        if (status != null && !status.isBlank()) {
            wrapper.eq(HealthAlert::getStatus, status.trim().toUpperCase(Locale.ROOT));
        }

        Page<HealthAlert> result = alertMapper.selectPage(new Page<>(current, pageSize), wrapper);
        return PageResult.of(result, this::toVO);
    }

    /**
     * 将预警置为已读，并校验归属，防止患者操作他人数据。
     *
     * @param alertId   预警 ID
     * @param patientId 当前患者 ID
     */
    @Transactional
    public void markRead(Long alertId, Long patientId) {
        HealthAlert alert = alertMapper.selectById(alertId);
        if (alert == null) {
            throw BizException.notFound("预警");
        }
        if (!Objects.equals(alert.getPatientId(), patientId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "无权操作他人的预警");
        }
        // 已处理（HANDLED）的预警不因「已读」回退状态；READ 重复调用保持幂等。
        if ("HANDLED".equals(alert.getStatus()) || "READ".equals(alert.getStatus())) {
            return;
        }
        alert.setStatus("READ");
        alert.setHandledAt(LocalDateTime.now());
        alertMapper.updateById(alert);
    }

    /**
     * 内部方法：规则引擎 / 定时任务产生一条预警。
     *
     * <p>去重策略：查询该患者同类型最近一条预警，若其创建时间在 30 分钟内则直接丢弃。
     * 该查询依赖 {@code health_alert(patient_id, alert_type, created_at)} 上的索引。</p>
     *
     * @param patientId 患者 ID
     * @param type      预警类型，如 HYPO / HYPER / RAPID_DROP / REMINDER
     * @param severity  严重程度：INFO / LOW / MEDIUM / HIGH
     * @param title     标题
     * @param message   文案（含行动建议）
     * @param readingId 关联血糖记录 ID，可为空
     * @param value     触发值，可为空
     * @return 新写入的预警；被去重丢弃时返回 {@code null}
     */
    @Transactional
    public HealthAlert raise(Long patientId,
                             String type,
                             String severity,
                             String title,
                             String message,
                             Long readingId,
                             BigDecimal value) {
        if (patientId == null || type == null || type.isBlank()) {
            log.warn("预警参数不完整，已忽略: patientId={}, type={}", patientId, type);
            return null;
        }

        LocalDateTime now = LocalDateTime.now();
        HealthAlert latest = alertMapper.selectOne(new LambdaQueryWrapper<HealthAlert>()
                .eq(HealthAlert::getPatientId, patientId)
                .eq(HealthAlert::getAlertType, type)
                .orderByDesc(HealthAlert::getCreatedAt)
                .orderByDesc(HealthAlert::getId)
                .last("LIMIT 1"));
        if (latest != null && latest.getCreatedAt() != null
                && latest.getCreatedAt().isAfter(now.minusMinutes(DEDUP_WINDOW_MINUTES))) {
            log.debug("预警去重: patientId={}, type={}, lastCreatedAt={}", patientId, type, latest.getCreatedAt());
            return null;
        }

        HealthAlert alert = new HealthAlert();
        alert.setPatientId(patientId);
        alert.setAlertType(type);
        alert.setSeverity(severity == null || severity.isBlank() ? "INFO" : severity);
        alert.setTitle(truncate(title, MAX_ALERT_TITLE_LENGTH));
        alert.setMessage(truncate(message, MAX_ALERT_MESSAGE_LENGTH));
        alert.setReadingId(readingId);
        alert.setValue(value);
        alert.setStatus("NEW");
        alert.setCreatedAt(now);
        alertMapper.insert(alert);

        log.info("生成健康预警: id={}, patientId={}, type={}, severity={}, value={}",
                alert.getId(), patientId, type, alert.getSeverity(), value);
        return alert;
    }

    /**
     * 按类型统计指定时间窗口内的预警数量，供运营看板使用。
     *
     * @param days 统计最近天数（含今天），范围 1~365
     * @return 各类型计数
     */
    public List<AlertTypeCount> stats(int days) {
        int safeDays = Math.min(Math.max(days, 1), 365);
        LocalDateTime from = LocalDate.now().minusDays(safeDays - 1L).atStartOfDay();
        List<Map<String, Object>> rows = alertMapper.countByType(from);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        return rows.stream()
                .map(row -> new AlertTypeCount(text(row, "alert_type", "type"), toLong(row, "cnt", "count")))
                .toList();
    }

    private AlertVO toVO(HealthAlert alert) {
        return new AlertVO(alert.getId(), alert.getAlertType(), alert.getSeverity(), alert.getTitle(),
                alert.getMessage(), alert.getValue(), alert.getStatus(), alert.getCreatedAt());
    }

    private static String truncate(String text, int maxLength) {
        if (text == null || text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength);
    }

    /**
     * 读取 Map 结果中的列值。H2 返回的列名可能大写、MySQL 可能小写下划线，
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

    private static String text(Map<String, Object> row, String... names) {
        Object v = value(row, names);
        return v == null ? null : v.toString();
    }

    private static long toLong(Map<String, Object> row, String... names) {
        Object v = value(row, names);
        if (v instanceof Number number) {
            return number.longValue();
        }
        if (v == null) {
            return 0L;
        }
        try {
            return Long.parseLong(v.toString());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private static String normalize(String key) {
        return key == null ? "" : key.replace("_", "").toLowerCase(Locale.ROOT);
    }
}
