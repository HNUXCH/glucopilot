package com.glucopilot.alert.dto;

/**
 * 按预警类型聚合的计数，供运营看板与后续预警分析使用。
 *
 * @param type  预警类型
 * @param count 数量
 */
public record AlertTypeCount(String type, long count) {
}
