package com.glucopilot.patient.dto;

import com.glucopilot.auth.dto.AuthDtos;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/**
 * 患者档案相关 DTO。
 */
public final class PatientDtos {

    private PatientDtos() {
    }

    public record ProfileUpdateReq(
            @Size(max = 32, message = "昵称不能超过 32 字") String nickname,
            Integer gender,
            @Min(value = 1900, message = "出生年份不合法") @Max(value = 2025, message = "出生年份不合法") Integer birthYear,
            @DecimalMin(value = "80.0", message = "身高不合法") @DecimalMax(value = "250.0", message = "身高不合法") BigDecimal heightCm,
            @DecimalMin(value = "20.0", message = "体重不合法") @DecimalMax(value = "300.0", message = "体重不合法") BigDecimal weightKg,
            String diabetesType,
            String diagnosedAt,
            @DecimalMin(value = "3.0", message = "目标下限不合法") @DecimalMax(value = "6.0", message = "目标下限不合法") BigDecimal targetLow,
            @DecimalMax(value = "14.0", message = "目标上限不合法") @DecimalMin(value = "8.0", message = "目标上限不合法") BigDecimal targetHigh,
            @Size(max = 32) String city
    ) {
    }

    public record PatientAdminVO(
            Long id,
            String nickname,
            String avatar,
            String phone,
            String diabetesType,
            Integer pointsBalance,
            String status,
            String deviceSn,
            String createdAt,
            String lastActiveAt
    ) {
    }

    public record PatientDetailVO(
            AuthDtos.PatientProfile profile,
            DeviceBrief device,
            AdminSummary summary,
            List<String> recentReadings
    ) {
    }

    public record DeviceBrief(Long id, String sn, String model, String status, Integer battery) {
    }

    public record AdminSummary(int count7d, Double avg7d, Double tir7d, int alerts7d) {
    }

    public record StatusUpdateReq(String status) {
    }
}
