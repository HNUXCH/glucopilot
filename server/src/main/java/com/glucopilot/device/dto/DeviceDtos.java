package com.glucopilot.device.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 设备相关 DTO。
 */
public final class DeviceDtos {

    private DeviceDtos() {
    }

    public record DeviceVO(
            Long id,
            String sn,
            String model,
            String firmwareVersion,
            Integer battery,
            String status,
            String lastHeartbeatAt,
            Long totalUploads,
            String boundNickname,
            Long boundPatientId,
            String activatedAt,
            String createdAt
    ) {
    }

    public record BindStatusVO(boolean bound, DeviceBriefVO device) {
    }

    public record DeviceBriefVO(Long id, String sn, String model, String battery, String status, String lastHeartbeatAt) {
    }

    public record BindReq(
            @NotBlank(message = "设备序列号不能为空")
            @Pattern(regexp = "^[A-Za-z0-9\\-]{4,64}$", message = "设备序列号格式不正确")
            String sn
    ) {
    }

    public record UpsertReq(
            @NotBlank(message = "设备序列号不能为空") @Size(max = 64) String sn,
            @NotBlank(message = "型号不能为空") @Size(max = 64) String model,
            @Size(max = 32) String firmwareVersion,
            @Size(max = 16) String status,
            @Size(max = 255) String remark
    ) {
    }

    public record HeartbeatReq(
            @NotBlank(message = "设备序列号不能为空") String sn,
            Integer battery
    ) {
    }
}
