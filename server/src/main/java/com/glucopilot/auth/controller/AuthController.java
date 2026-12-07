package com.glucopilot.auth.controller;

import com.glucopilot.auth.dto.AuthDtos;
import com.glucopilot.auth.service.AuthService;
import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.security.AuthPrincipal;
import com.glucopilot.common.security.UserContext;
import com.glucopilot.patient.entity.Patient;
import com.glucopilot.patient.mapper.PatientMapper;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口（公开）。
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final PatientMapper patientMapper;

    public AuthController(AuthService authService, PatientMapper patientMapper) {
        this.authService = authService;
        this.patientMapper = patientMapper;
    }

    @PostMapping("/admin/login")
    public ApiResponse<AuthDtos.LoginResp> adminLogin(@Valid @RequestBody AuthDtos.AdminLoginReq req) {
        return ApiResponse.ok(authService.adminLogin(req));
    }

    @PostMapping("/patient/login")
    public ApiResponse<AuthDtos.LoginResp> patientLogin(@Valid @RequestBody AuthDtos.PatientLoginReq req) {
        return ApiResponse.ok(authService.patientLogin(req));
    }

    /**
     * 刷新当前用户信息。患者端每次启动时调用，顺便刷新缓存里的档案。
     */
    @GetMapping("/me")
    public ApiResponse<AuthDtos.MeResp> me() {
        AuthPrincipal principal = UserContext.get();
        if (principal == null) {
            return ApiResponse.fail(com.glucopilot.common.api.ErrorCode.UNAUTHORIZED);
        }
        return ApiResponse.ok(new AuthDtos.MeResp(principal.type().name(), principal.id(), principal.name(), principal.role()));
    }

    /**
     * 患者端启动时拉取完整档案（合并到 me 接口，减少一次往返）。
     */
    @GetMapping("/me/profile")
    public ApiResponse<AuthDtos.PatientProfile> myProfile() {
        Long patientId = UserContext.requirePatientId();
        Patient patient = patientMapper.selectById(patientId);
        if (patient == null) {
            return ApiResponse.fail(com.glucopilot.common.api.ErrorCode.NOT_FOUND);
        }
        return ApiResponse.ok(authService.toProfile(patient));
    }
}
