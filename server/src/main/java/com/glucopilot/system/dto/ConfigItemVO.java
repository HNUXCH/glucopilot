package com.glucopilot.system.dto;

/**
 * 系统配置项视图，字段与 {@code docs/api.md} 第 8.8 节保持一致。
 *
 * @param key         配置键，例如 {@code ai.enabled}
 * @param value       配置值，统一以字符串存储
 * @param description 配置说明
 */
public record ConfigItemVO(String key, String value, String description) {
}
