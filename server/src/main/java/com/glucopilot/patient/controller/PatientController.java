package com.glucopilot.patient.controller;

import com.glucopilot.auth.dto.AuthDtos;
import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.security.UserContext;
import com.glucopilot.patient.dto.PatientDtos;
import com.glucopilot.patient.service.PatientService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 患者端个人档案接口。
 */
@RestController
@RequestMapping("/api/v1/patient")
public class PatientController {

    private final PatientService patientService;

    public PatientController(PatientService patientService) {
        this.patientService = patientService;
    }

    @GetMapping("/profile")
    public ApiResponse<AuthDtos.PatientProfile> profile() {
        return ApiResponse.ok(patientService.profile(UserContext.requirePatientId()));
    }

    @PutMapping("/profile")
    public ApiResponse<AuthDtos.PatientProfile> update(@Valid @RequestBody PatientDtos.ProfileUpdateReq req) {
        return ApiResponse.ok(patientService.update(UserContext.requirePatientId(), req));
    }
}
