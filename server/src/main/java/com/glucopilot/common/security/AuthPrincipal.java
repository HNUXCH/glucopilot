package com.glucopilot.common.security;

/**
 * 已认证的调用方信息。
 *
 * @param type 主体类型：PATIENT / ADMIN
 * @param id   主体主键
 * @param name 展示名（患者昵称 / 管理员用户名）
 * @param role 角色，患者固定 PATIENT，管理员为 SUPER_ADMIN / OPERATOR / AUDITOR
 */
public record AuthPrincipal(PrincipalType type, Long id, String name, String role) {

    public boolean isAdmin() {
        return type == PrincipalType.ADMIN;
    }

    public boolean isPatient() {
        return type == PrincipalType.PATIENT;
    }
}
