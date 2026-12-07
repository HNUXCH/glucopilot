package com.glucopilot.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.glucopilot.auth.dto.AuthDtos;
import com.glucopilot.auth.entity.SysAdmin;
import com.glucopilot.auth.mapper.SysAdminMapper;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.exception.BizException;
import com.glucopilot.common.security.JwtService;
import com.glucopilot.patient.entity.Patient;
import com.glucopilot.patient.mapper.PatientMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.concurrent.ThreadLocalRandom;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 双域认证服务。
 */
@Slf4j
@Service
public class AuthService {

    private static final String[] NICKNAME_PREFIX = {"控糖小达人", "糖友", "甜心", "健康管家", "稳糖君"};

    private final SysAdminMapper adminMapper;
    private final PatientMapper patientMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginAttemptService loginAttemptService;

    public AuthService(SysAdminMapper adminMapper,
                       PatientMapper patientMapper,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       LoginAttemptService loginAttemptService) {
        this.adminMapper = adminMapper;
        this.patientMapper = patientMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.loginAttemptService = loginAttemptService;
    }

    public AuthDtos.LoginResp adminLogin(AuthDtos.AdminLoginReq req) {
        String username = req.username().trim();
        if (loginAttemptService.isLocked(username)) {
            throw new BizException(ErrorCode.ACCOUNT_LOCKED);
        }
        SysAdmin admin = adminMapper.selectOne(new LambdaQueryWrapper<SysAdmin>()
                .eq(SysAdmin::getUsername, username));
        if (admin == null || !passwordEncoder.matches(req.password(), admin.getPasswordHash())) {
            loginAttemptService.onFailure(username);
            int remaining = loginAttemptService.remainingAttempts(username);
            throw new BizException(ErrorCode.LOGIN_FAILED,
                    remaining > 0 ? "用户名或密码错误，还可尝试 " + remaining + " 次" : ErrorCode.ACCOUNT_LOCKED.message());
        }
        if (admin.getStatus() == null || admin.getStatus() != 1) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        }
        loginAttemptService.onSuccess(username);

        admin.setLastLoginAt(LocalDateTime.now());
        adminMapper.updateById(admin);

        String token = jwtService.issueAdmin(admin.getId(), admin.getUsername(), admin.getRole());
        return new AuthDtos.LoginResp(token, jwtService.ttlSeconds(com.glucopilot.common.security.PrincipalType.ADMIN),
                new AuthDtos.AdminVO(admin.getId(), admin.getUsername(), admin.getRealName(), admin.getRole()),
                null);
    }

    @Transactional(rollbackFor = Exception.class)
    public AuthDtos.LoginResp patientLogin(AuthDtos.PatientLoginReq req) {
        String openId = req.openId().trim();
        Patient patient = patientMapper.selectOne(new LambdaQueryWrapper<Patient>().eq(Patient::getOpenId, openId));
        if (patient == null) {
            patient = register(openId);
        }
        if (!"ACTIVE".equals(patient.getStatus())) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED, "账号已被停用，请联系客服");
        }
        patient.setLastActiveAt(LocalDateTime.now());
        patientMapper.updateById(patient);

        String token = jwtService.issuePatient(patient.getId(), patient.getNickname());
        return new AuthDtos.LoginResp(token,
                jwtService.ttlSeconds(com.glucopilot.common.security.PrincipalType.PATIENT),
                null, toProfile(patient));
    }

    private Patient register(String openId) {
        Patient patient = new Patient();
        patient.setOpenId(openId);
        patient.setNickname(NICKNAME_PREFIX[ThreadLocalRandom.current().nextInt(NICKNAME_PREFIX.length)]
                + ThreadLocalRandom.current().nextInt(1000, 9999));
        patient.setGender(0);
        patient.setDiabetesType("T2");
        patient.setTargetLow(new BigDecimal("3.9"));
        patient.setTargetHigh(new BigDecimal("10.0"));
        patient.setPointsBalance(0);
        patient.setStatus("ACTIVE");
        patient.setCity("杭州");
        patient.setLastActiveAt(LocalDateTime.now());
        patientMapper.insert(patient);
        log.info("新患者注册: id={} openId={}", patient.getId(), openId);
        return patient;
    }

    public AuthDtos.PatientProfile toProfile(Patient p) {
        return new AuthDtos.PatientProfile(
                p.getId(), p.getOpenId(), p.getNickname(), p.getAvatar(), p.getGender(), p.getBirthYear(),
                p.getHeightCm() == null ? null : p.getHeightCm().doubleValue(),
                p.getWeightKg() == null ? null : p.getWeightKg().doubleValue(),
                p.getDiabetesType(),
                p.getDiagnosedAt() == null ? null : p.getDiagnosedAt().toString(),
                p.getTargetLow() == null ? null : p.getTargetLow().doubleValue(),
                p.getTargetHigh() == null ? null : p.getTargetHigh().doubleValue(),
                p.getPointsBalance(), p.getCity());
    }
}
