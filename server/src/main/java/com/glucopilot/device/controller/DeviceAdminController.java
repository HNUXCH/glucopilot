package com.glucopilot.device.controller;

import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.device.dto.DeviceDtos;
import com.glucopilot.device.service.DeviceService;
import com.glucopilot.system.service.AuditLogService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营端设备管理。
 */
@RestController
@RequestMapping("/api/v1/admin/devices")
public class DeviceAdminController {

    private final DeviceService deviceService;
    private final AuditLogService auditLogService;

    public DeviceAdminController(DeviceService deviceService, AuditLogService auditLogService) {
        this.deviceService = deviceService;
        this.auditLogService = auditLogService;
    }

    @GetMapping
    public ApiResponse<PageResult<DeviceDtos.DeviceVO>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size) {
        return ApiResponse.ok(deviceService.adminPage(keyword, status, page, Math.min(size, 100)));
    }

    @GetMapping("/{id}")
    public ApiResponse<DeviceDtos.DeviceVO> detail(@PathVariable Long id) {
        return ApiResponse.ok(deviceService.adminDetail(id));
    }

    @PostMapping
    public ApiResponse<Long> create(@Valid @RequestBody DeviceDtos.UpsertReq req) {
        Long id = deviceService.adminCreate(req);
        auditLogService.record("DEVICE_CREATE", "device:" + id, req.sn());
        return ApiResponse.ok(id);
    }

    @PutMapping("/{id}")
    public ApiResponse<Void> update(@PathVariable Long id, @Valid @RequestBody DeviceDtos.UpsertReq req) {
        deviceService.adminUpdate(id, req);
        auditLogService.record("DEVICE_UPDATE", "device:" + id, req.sn());
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        deviceService.adminDelete(id);
        auditLogService.record("DEVICE_DELETE", "device:" + id, null);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/unbind")
    public ApiResponse<Void> unbind(@PathVariable Long id) {
        deviceService.adminUnbind(id);
        auditLogService.record("DEVICE_UNBIND", "device:" + id, null);
        return ApiResponse.ok();
    }
}
