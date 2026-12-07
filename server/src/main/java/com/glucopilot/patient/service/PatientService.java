package com.glucopilot.patient.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.glucopilot.auth.dto.AuthDtos;
import com.glucopilot.auth.service.AuthService;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.exception.BizException;
import com.glucopilot.device.entity.Device;
import com.glucopilot.device.mapper.DeviceMapper;
import com.glucopilot.glucose.dto.GlucoseDtos;
import com.glucopilot.glucose.entity.GlucoseReading;
import com.glucopilot.glucose.mapper.GlucoseReadingMapper;
import com.glucopilot.glucose.service.GlucoseAnalyticsService;
import com.glucopilot.patient.dto.PatientDtos;
import com.glucopilot.patient.entity.Patient;
import com.glucopilot.patient.mapper.PatientMapper;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 患者档案服务。
 */
@Slf4j
@Service
public class PatientService {

    private final PatientMapper patientMapper;
    private final DeviceMapper deviceMapper;
    private final GlucoseReadingMapper readingMapper;
    private final GlucoseAnalyticsService analyticsService;
    private final AuthService authService;

    public PatientService(PatientMapper patientMapper,
                          DeviceMapper deviceMapper,
                          GlucoseReadingMapper readingMapper,
                          GlucoseAnalyticsService analyticsService,
                          AuthService authService) {
        this.patientMapper = patientMapper;
        this.deviceMapper = deviceMapper;
        this.readingMapper = readingMapper;
        this.analyticsService = analyticsService;
        this.authService = authService;
    }

    public AuthDtos.PatientProfile profile(Long patientId) {
        Patient patient = patientMapper.selectById(patientId);
        if (patient == null) {
            throw BizException.notFound("患者");
        }
        return authService.toProfile(patient);
    }

    @Transactional(rollbackFor = Exception.class)
    public AuthDtos.PatientProfile update(Long patientId, PatientDtos.ProfileUpdateReq req) {
        Patient patient = patientMapper.selectById(patientId);
        if (patient == null) {
            throw BizException.notFound("患者");
        }
        if (StringUtils.hasText(req.nickname())) {
            patient.setNickname(req.nickname().trim());
        }
        if (req.gender() != null) {
            patient.setGender(req.gender());
        }
        if (req.birthYear() != null) {
            patient.setBirthYear(req.birthYear());
        }
        if (req.heightCm() != null) {
            patient.setHeightCm(req.heightCm());
        }
        if (req.weightKg() != null) {
            patient.setWeightKg(req.weightKg());
        }
        if (StringUtils.hasText(req.diabetesType())) {
            patient.setDiabetesType(req.diabetesType());
        }
        if (StringUtils.hasText(req.diagnosedAt())) {
            try {
                patient.setDiagnosedAt(LocalDate.parse(req.diagnosedAt()));
            } catch (Exception ex) {
                throw new BizException(ErrorCode.BAD_REQUEST, "确诊日期格式应为 yyyy-MM-dd");
            }
        }
        if (req.targetLow() != null && req.targetHigh() != null) {
            if (req.targetLow().compareTo(req.targetHigh()) >= 0) {
                throw new BizException(ErrorCode.BAD_REQUEST, "目标下限必须小于上限");
            }
        }
        if (req.targetLow() != null) {
            patient.setTargetLow(req.targetLow());
        }
        if (req.targetHigh() != null) {
            patient.setTargetHigh(req.targetHigh());
        }
        if (StringUtils.hasText(req.city())) {
            patient.setCity(req.city());
        }
        patientMapper.updateById(patient);
        return authService.toProfile(patient);
    }

    public PageResult<PatientDtos.PatientAdminVO> adminPage(String keyword, String status, long page, long size) {
        LambdaQueryWrapper<Patient> wrapper = new LambdaQueryWrapper<Patient>()
                .eq(StringUtils.hasText(status), Patient::getStatus, status)
                .and(StringUtils.hasText(keyword), w -> w
                        .like(Patient::getNickname, keyword)
                        .or().like(Patient::getPhone, keyword)
                        .or().like(Patient::getOpenId, keyword))
                .orderByDesc(Patient::getCreatedAt);
        Page<Patient> result = patientMapper.selectPage(new Page<>(page, size), wrapper);

        List<Long> ids = result.getRecords().stream().map(Patient::getId).toList();
        java.util.Map<Long, String> deviceSnMap = new java.util.HashMap<>();
        if (!ids.isEmpty()) {
            deviceMapper.selectList(new LambdaQueryWrapper<Device>().in(Device::getBoundPatientId, ids))
                    .forEach(d -> deviceSnMap.put(d.getBoundPatientId(), d.getSn()));
        }

        return PageResult.of(result, p -> new PatientDtos.PatientAdminVO(
                p.getId(), p.getNickname(), p.getAvatar(), maskPhone(p.getPhone()), p.getDiabetesType(),
                p.getPointsBalance(), p.getStatus(), deviceSnMap.get(p.getId()),
                p.getCreatedAt() == null ? null : p.getCreatedAt().toString(),
                p.getLastActiveAt() == null ? null : p.getLastActiveAt().toString()));
    }

    public PatientDtos.PatientDetailVO adminDetail(Long patientId) {
        Patient patient = patientMapper.selectById(patientId);
        if (patient == null) {
            throw BizException.notFound("患者");
        }
        Device device = deviceMapper.selectOne(new LambdaQueryWrapper<Device>()
                .eq(Device::getBoundPatientId, patientId).last("LIMIT 1"));
        PatientDtos.DeviceBrief deviceBrief = device == null ? null
                : new PatientDtos.DeviceBrief(device.getId(), device.getSn(), device.getModel(), device.getStatus(), device.getBattery());

        GlucoseDtos.SummaryVO summary = analyticsService.summary(patientId, 7);
        PatientDtos.AdminSummary adminSummary = new PatientDtos.AdminSummary(
                summary.count(), summary.avg(), summary.tir(), 0);

        List<String> recent = readingMapper.selectRecent(patientId, 5).stream()
                .map(r -> r.getMeasuredAt() + " " + r.getValue() + " mmol/L")
                .toList();

        return new PatientDtos.PatientDetailVO(authService.toProfile(patient), deviceBrief, adminSummary, recent);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateStatus(Long patientId, String status) {
        if (!"ACTIVE".equals(status) && !"DISABLED".equals(status)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "状态只能是 ACTIVE 或 DISABLED");
        }
        Patient patient = patientMapper.selectById(patientId);
        if (patient == null) {
            throw BizException.notFound("患者");
        }
        patient.setStatus(status);
        patientMapper.updateById(patient);
    }

    public long countNewSince(LocalDateTime from) {
        return patientMapper.selectCount(new LambdaQueryWrapper<Patient>().ge(Patient::getCreatedAt, from));
    }

    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
