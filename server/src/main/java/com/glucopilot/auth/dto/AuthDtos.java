package com.glucopilot.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 认证相关 DTO。
 */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record AdminLoginReq(
            @NotBlank(message = "用户名不能为空") String username,
            @NotBlank(message = "密码不能为空") String password
    ) {
    }

    /**
     * 演示环境简化登录：生产环境应替换为微信 code2session 换取 openId。
     */
    public record PatientLoginReq(
            @NotBlank(message = "openId 不能为空") @Size(max = 64, message = "openId 过长") String openId
    ) {
    }

    public record AdminVO(Long id, String username, String realName, String role) {
    }

    public record PatientProfile(
            Long id,
            String openId,
            String nickname,
            String avatar,
            Integer gender,
            Integer birthYear,
            Double heightCm,
            Double weightKg,
            String diabetesType,
            String diagnosedAt,
            Double targetLow,
            Double targetHigh,
            Integer pointsBalance,
            String city
    ) {
    }

    public record LoginResp(String token, long expiresIn, AdminVO admin, PatientProfile patient) {
    }

    public record MeResp(String principalType, Long id, String name, String role) {
    }
}
