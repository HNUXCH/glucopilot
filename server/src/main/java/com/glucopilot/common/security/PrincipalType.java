package com.glucopilot.common.security;

/**
 * 认证主体类型。患者端与运营端使用两套互不通用的 Token。
 */
public enum PrincipalType {
    PATIENT,
    ADMIN
}
