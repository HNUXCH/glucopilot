package com.glucopilot.device.controller;

import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.security.UserContext;
import com.glucopilot.device.dto.DeviceDtos;
import com.glucopilot.device.service.DeviceService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 患者端设备绑定接口。
 */
@RestController
@RequestMapping("/api/v1/patient/device")
public class DeviceController {

    private final DeviceService deviceService;

    public DeviceController(DeviceService deviceService) {
        this.deviceService = deviceService;
    }

    @GetMapping
    public ApiResponse<DeviceDtos.BindStatusVO> current() {
        return ApiResponse.ok(deviceService.current(UserContext.requirePatientId()));
    }

    @PostMapping("/bind")
    public ApiResponse<DeviceDtos.DeviceBriefVO> bind(@Valid @RequestBody DeviceDtos.BindReq req) {
        return ApiResponse.ok(deviceService.bind(UserContext.requirePatientId(), req.sn()));
    }

    @DeleteMapping
    public ApiResponse<Void> unbind() {
        deviceService.unbind(UserContext.requirePatientId());
        return ApiResponse.ok();
    }
}
