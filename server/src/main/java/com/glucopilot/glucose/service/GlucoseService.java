package com.glucopilot.glucose.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.glucopilot.ai.service.AiClient;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.event.GlucoseRecordedEvent;
import com.glucopilot.common.exception.BizException;
import com.glucopilot.device.entity.Device;
import com.glucopilot.device.mapper.DeviceMapper;
import com.glucopilot.glucose.dto.GlucoseDtos;
import com.glucopilot.glucose.entity.GlucoseReading;
import com.glucopilot.glucose.mapper.GlucoseReadingMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 血糖记录写入与查询。
 *
 * <p>写入后发布 {@link GlucoseRecordedEvent}，由预警与积分模块异步消费，
 * 避免「记录血糖」这个高频操作耦合过多下游逻辑。</p>
 */
@Slf4j
@Service
public class GlucoseService {

    private final GlucoseReadingMapper readingMapper;
    private final GlucoseAnalyticsService analyticsService;
    private final DeviceMapper deviceMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final AiClient aiClient;

    public GlucoseService(GlucoseReadingMapper readingMapper,
                          GlucoseAnalyticsService analyticsService,
                          DeviceMapper deviceMapper,
                          ApplicationEventPublisher eventPublisher,
                          AiClient aiClient) {
        this.readingMapper = readingMapper;
        this.analyticsService = analyticsService;
        this.deviceMapper = deviceMapper;
        this.eventPublisher = eventPublisher;
        this.aiClient = aiClient;
    }

    @Transactional(rollbackFor = Exception.class)
    public GlucoseDtos.ReadingVO create(Long patientId, GlucoseDtos.ReadingCreateReq req) {
        LocalDateTime measuredAt = req.measuredAt() == null ? LocalDateTime.now() : req.measuredAt();
        if (measuredAt.isAfter(LocalDateTime.now().plusMinutes(5))) {
            throw new BizException(ErrorCode.BAD_REQUEST, "测量时间不能晚于当前时间");
        }

        GlucoseReading reading = new GlucoseReading();
        reading.setPatientId(patientId);
        reading.setValue(req.value());
        reading.setMeasuredAt(measuredAt);
        reading.setPeriod(req.period() == null || req.period().isBlank() ? inferPeriod(measuredAt) : req.period());
        reading.setSource("MANUAL");
        reading.setLevel(analyticsService.levelOf(req.value()));
        reading.setNote(req.note());

        Device device = deviceMapper.selectOne(new LambdaQueryWrapper<Device>()
                .eq(Device::getBoundPatientId, patientId)
                .eq(Device::getDeleted, 0)
                .last("LIMIT 1"));
        if (device != null) {
            reading.setDeviceId(device.getId());
            device.setTotalUploads((device.getTotalUploads() == null ? 0 : device.getTotalUploads()) + 1);
            device.setLastHeartbeatAt(LocalDateTime.now());
            deviceMapper.updateById(device);
        }

        readingMapper.insert(reading);

        eventPublisher.publishEvent(new GlucoseRecordedEvent(
                patientId, reading.getId(), reading.getValue(), reading.getLevel(),
                reading.getPeriod(), reading.getMeasuredAt()));

        return toVO(reading);
    }

    public PageResult<GlucoseDtos.ReadingVO> page(Long patientId, LocalDateTime from, LocalDateTime to,
                                                  String period, long page, long size) {
        LambdaQueryWrapper<GlucoseReading> wrapper = new LambdaQueryWrapper<GlucoseReading>()
                .eq(GlucoseReading::getPatientId, patientId)
                .ge(from != null, GlucoseReading::getMeasuredAt, from)
                .lt(to != null, GlucoseReading::getMeasuredAt, to)
                .eq(period != null && !period.isBlank(), GlucoseReading::getPeriod, period)
                .orderByDesc(GlucoseReading::getMeasuredAt);
        Page<GlucoseReading> result = readingMapper.selectPage(new Page<>(page, size), wrapper);
        return PageResult.of(result, this::toVO);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long patientId, Long id) {
        GlucoseReading reading = readingMapper.selectById(id);
        if (reading == null) {
            throw BizException.notFound("血糖记录");
        }
        if (!reading.getPatientId().equals(patientId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "无权删除他人的记录");
        }
        readingMapper.deleteById(id);
    }

    public GlucoseDtos.ReadingVO latest(Long patientId) {
        List<GlucoseReading> list = readingMapper.selectRecent(patientId, 1);
        return list.isEmpty() ? null : toVO(list.get(0));
    }

    /**
     * 调用 Python AI 服务做未来 2 小时血糖预测。
     * AI 服务不可用时返回空结果而不是报错，保证首页不白屏。
     */
    public GlucoseDtos.ForecastVO forecast(Long patientId, int horizonMinutes) {
        List<GlucoseReading> recent = readingMapper.selectRecent(patientId, 24);
        if (recent.size() < 4) {
            return new GlucoseDtos.ForecastVO(LocalDateTime.now().toString(), "insufficient-data",
                    List.of(), null, null);
        }
        List<java.util.Map<String, Object>> history = new ArrayList<>();
        for (int i = recent.size() - 1; i >= 0; i--) {
            GlucoseReading r = recent.get(i);
            history.add(java.util.Map.of(
                    "ts", r.getMeasuredAt().toString(),
                    "value", r.getValue().doubleValue()));
        }
        try {
            JsonNode resp = aiClient.postJson("/v1/predict/glucose", java.util.Map.of(
                    "patient_id", patientId,
                    "history", history,
                    "horizon_minutes", horizonMinutes,
                    "step_minutes", 30));
            List<GlucoseDtos.ForecastPointVO> points = new ArrayList<>();
            for (JsonNode p : resp.path("points")) {
                points.add(new GlucoseDtos.ForecastPointVO(
                        p.path("ts").asText(), p.path("value").asDouble(),
                        p.path("lower").asDouble(), p.path("upper").asDouble()));
            }
            return new GlucoseDtos.ForecastVO(
                    LocalDateTime.now().toString(),
                    resp.path("model").asText("gbdt-v1"),
                    points,
                    resp.path("risk_of_hypo").asDouble(0),
                    resp.path("risk_of_hyper").asDouble(0));
        } catch (Exception ex) {
            log.warn("血糖预测失败: {}", ex.getMessage());
            return new GlucoseDtos.ForecastVO(LocalDateTime.now().toString(), "unavailable",
                    List.of(), null, null);
        }
    }

    private GlucoseDtos.ReadingVO toVO(GlucoseReading r) {
        return new GlucoseDtos.ReadingVO(r.getId(), r.getValue(), r.getMeasuredAt(), r.getPeriod(),
                r.getLevel(), r.getSource(), r.getNote());
    }

    /** 根据时间推断测量时段，减少用户操作成本。 */
    private String inferPeriod(LocalDateTime time) {
        int hour = time.getHour();
        if (hour >= 5 && hour < 9) {
            return "FASTING";
        }
        if (hour >= 9 && hour < 11) {
            return "BREAKFAST_2H";
        }
        if (hour >= 11 && hour < 14) {
            return "LUNCH_2H";
        }
        if (hour >= 14 && hour < 18) {
            return "RANDOM";
        }
        if (hour >= 18 && hour < 21) {
            return "DINNER_2H";
        }
        if (hour >= 21 && hour < 24) {
            return "BEDTIME";
        }
        return "NIGHT";
    }

    /** 设备上报入口（模拟硬件上报，供演示用）。 */
    @Transactional(rollbackFor = Exception.class)
    public void ingestFromDevice(String sn, BigDecimal value, LocalDateTime measuredAt) {
        Device device = deviceMapper.selectOne(new LambdaQueryWrapper<Device>().eq(Device::getSn, sn));
        if (device == null) {
            throw new BizException(ErrorCode.DEVICE_NOT_FOUND);
        }
        if (device.getBoundPatientId() == null) {
            throw new BizException(ErrorCode.CONFLICT, "设备未绑定用户，无法上报");
        }
        GlucoseDtos.ReadingCreateReq req = new GlucoseDtos.ReadingCreateReq(value, measuredAt, null, "设备自动上报");
        create(device.getBoundPatientId(), req);
        device.setTotalUploads((device.getTotalUploads() == null ? 0 : device.getTotalUploads()) + 1);
        device.setLastHeartbeatAt(LocalDateTime.now());
        device.setBattery(Math.max(5, (device.getBattery() == null ? 100 : device.getBattery()) - 1));
        deviceMapper.updateById(device);
    }

    public long countToday(Long patientId) {
        return readingMapper.selectCount(new LambdaQueryWrapper<GlucoseReading>()
                .eq(GlucoseReading::getPatientId, patientId)
                .ge(GlucoseReading::getMeasuredAt, LocalDate.now().atStartOfDay()));
    }
}
