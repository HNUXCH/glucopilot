package com.glucopilot.ai.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.glucopilot.alert.entity.HealthAlert;
import com.glucopilot.alert.entity.Reminder;
import com.glucopilot.alert.mapper.AlertMapper;
import com.glucopilot.alert.mapper.ReminderMapper;
import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.exception.BizException;
import com.glucopilot.glucose.dto.GlucoseDtos;
import com.glucopilot.glucose.entity.GlucoseReading;
import com.glucopilot.glucose.mapper.GlucoseReadingMapper;
import com.glucopilot.glucose.service.GlucoseAnalyticsService;
import com.glucopilot.patient.entity.Patient;
import com.glucopilot.patient.mapper.PatientMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 面向 Python AI 服务的内部工具接口（Function Calling 的执行端点）。
 *
 * <p>为什么单独开一个 {@code /internal} 前缀：</p>
 * <ul>
 *   <li>不走患者 JWT，改用服务间共享令牌，避免把用户凭证传给 AI 服务；</li>
 *   <li>权限收敛：AI 服务只能读到「聚合后的健康数据」，拿不到手机号等敏感字段；</li>
 *   <li>便于后续接入 mTLS 或服务网格。</li>
 * </ul>
 */
@RestController
@RequestMapping("/internal/v1/tools")
public class InternalToolController {

    private final PatientMapper patientMapper;
    private final GlucoseAnalyticsService analyticsService;
    private final GlucoseReadingMapper readingMapper;
    private final AlertMapper alertMapper;
    private final ReminderMapper reminderMapper;

    public InternalToolController(PatientMapper patientMapper,
                                  GlucoseAnalyticsService analyticsService,
                                  GlucoseReadingMapper readingMapper,
                                  AlertMapper alertMapper,
                                  ReminderMapper reminderMapper) {
        this.patientMapper = patientMapper;
        this.analyticsService = analyticsService;
        this.readingMapper = readingMapper;
        this.alertMapper = alertMapper;
        this.reminderMapper = reminderMapper;
    }

    @GetMapping("/patients/{patientId}/profile")
    public ApiResponse<Map<String, Object>> profile(@PathVariable Long patientId) {
        Patient patient = patientMapper.selectById(patientId);
        if (patient == null) {
            throw BizException.notFound("患者");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("nickname", patient.getNickname());
        data.put("diabetesType", patient.getDiabetesType());
        data.put("targetLow", patient.getTargetLow());
        data.put("targetHigh", patient.getTargetHigh());
        data.put("heightCm", patient.getHeightCm());
        data.put("weightKg", patient.getWeightKg());
        data.put("diagnosedAt", patient.getDiagnosedAt() == null ? null : patient.getDiagnosedAt().toString());
        data.put("age", patient.getBirthYear() == null ? null : LocalDate.now().getYear() - patient.getBirthYear());
        return ApiResponse.ok(data);
    }

    @GetMapping("/patients/{patientId}/glucose/summary")
    public ApiResponse<GlucoseDtos.SummaryVO> summary(@PathVariable Long patientId,
                                                      @RequestParam(defaultValue = "7") int days) {
        return ApiResponse.ok(analyticsService.summary(patientId, Math.min(Math.max(days, 1), 90)));
    }

    @GetMapping("/patients/{patientId}/glucose/readings")
    public ApiResponse<List<Map<String, Object>>> readings(@PathVariable Long patientId,
                                                           @RequestParam(defaultValue = "10") int limit) {
        List<GlucoseReading> list = readingMapper.selectRecent(patientId, Math.min(Math.max(limit, 1), 50));
        List<Map<String, Object>> data = list.stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("value", r.getValue());
            m.put("measuredAt", r.getMeasuredAt().toString());
            m.put("period", r.getPeriod());
            m.put("level", r.getLevel());
            return m;
        }).toList();
        return ApiResponse.ok(data);
    }

    @GetMapping("/patients/{patientId}/alerts")
    public ApiResponse<List<Map<String, Object>>> alerts(@PathVariable Long patientId,
                                                         @RequestParam(defaultValue = "5") int limit) {
        List<HealthAlert> list = alertMapper.selectList(new LambdaQueryWrapper<HealthAlert>()
                .eq(HealthAlert::getPatientId, patientId)
                .orderByDesc(HealthAlert::getCreatedAt)
                .last("LIMIT " + Math.min(Math.max(limit, 1), 20)));
        List<Map<String, Object>> data = list.stream().map(a -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("alertType", a.getAlertType());
            m.put("severity", a.getSeverity());
            m.put("title", a.getTitle());
            m.put("value", a.getValue());
            m.put("createdAt", a.getCreatedAt() == null ? null : a.getCreatedAt().toString());
            return m;
        }).toList();
        return ApiResponse.ok(data);
    }

    /**
     * Agent 写操作：为用户创建一条测糖提醒。
     */
    @PostMapping("/patients/{patientId}/reminders")
    public ApiResponse<Map<String, Object>> createReminder(@PathVariable Long patientId,
                                                           @RequestBody Map<String, Object> body) {
        String label = String.valueOf(body.getOrDefault("label", "测血糖"));
        String timeText = String.valueOf(body.getOrDefault("remindTime", "07:00"));
        String weekdays = String.valueOf(body.getOrDefault("weekdays", "1,2,3,4,5,6,7"));

        if (!weekdays.matches("^[1-7](,[1-7])*$")) {
            throw new BizException(ErrorCode.BAD_REQUEST, "weekdays 格式应为 1,2,3");
        }
        LocalTime time;
        try {
            time = LocalTime.parse(timeText.length() == 5 ? timeText : String.format("%05d", Integer.parseInt(timeText)));
        } catch (Exception ex) {
            throw new BizException(ErrorCode.BAD_REQUEST, "remindTime 格式应为 HH:mm");
        }

        long exists = reminderMapper.selectCount(new LambdaQueryWrapper<Reminder>()
                .eq(Reminder::getPatientId, patientId)
                .eq(Reminder::getRemindTime, time)
                .eq(Reminder::getLabel, label));
        if (exists > 0) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("created", false);
            data.put("message", "已存在相同时间的提醒");
            return ApiResponse.ok(data);
        }

        Reminder reminder = new Reminder();
        reminder.setPatientId(patientId);
        reminder.setLabel(label);
        reminder.setRemindTime(time);
        reminder.setWeekdays(weekdays);
        reminder.setEnabled(1);
        reminder.setCreatedAt(LocalDateTime.now());
        reminderMapper.insert(reminder);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("created", true);
        data.put("id", reminder.getId());
        data.put("label", label);
        data.put("remindTime", time.toString());
        data.put("weekdays", weekdays);
        return ApiResponse.ok(data);
    }

    /** 供 AI 服务做健康探活时的反向依赖检查。 */
    @GetMapping("/ping")
    public ApiResponse<Map<String, Object>> ping() {
        return ApiResponse.ok(Map.of("pong", true, "at", LocalDateTime.now().toString()));
    }

    /** BigDecimal 空值兼容（部分工具调用需要）。 */
    @SuppressWarnings("unused")
    private BigDecimal nullSafe(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
