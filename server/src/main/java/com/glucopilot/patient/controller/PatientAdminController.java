package com.glucopilot.patient.controller;

import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.patient.dto.PatientDtos;
import com.glucopilot.patient.service.PatientService;
import com.glucopilot.system.service.AuditLogService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营端患者管理。
 */
@RestController
@RequestMapping("/api/v1/admin/patients")
public class PatientAdminController {

    private final PatientService patientService;
    private final AuditLogService auditLogService;

    public PatientAdminController(PatientService patientService, AuditLogService auditLogService) {
        this.patientService = patientService;
        this.auditLogService = auditLogService;
    }

    @GetMapping
    public ApiResponse<PageResult<PatientDtos.PatientAdminVO>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size) {
        return ApiResponse.ok(patientService.adminPage(keyword, status, page, Math.min(size, 100)));
    }

    @GetMapping("/{id}")
    public ApiResponse<PatientDtos.PatientDetailVO> detail(@PathVariable Long id) {
        return ApiResponse.ok(patientService.adminDetail(id));
    }

    @PutMapping("/{id}/status")
    public ApiResponse<Void> updateStatus(@PathVariable Long id, @RequestBody PatientDtos.StatusUpdateReq req) {
        patientService.updateStatus(id, req.status());
        auditLogService.record("PATIENT_STATUS_UPDATE", "patient:" + id, "status=" + req.status());
        return ApiResponse.ok();
    }
}
