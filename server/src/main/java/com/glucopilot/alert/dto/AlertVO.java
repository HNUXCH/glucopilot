package com.glucopilot.alert.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 患者端健康预警视图对象，字段与 {@code docs/api.md} 第 6 节保持一致。
 *
 * @param id        预警 ID
 * @param alertType 预警类型：HYPO / HYPER / RAPID_DROP / REMINDER 等
 * @param severity  严重程度：INFO / LOW / MEDIUM / HIGH
 * @param title     标题
 * @param message   详细文案与行动建议
 * @param value     触发预警时的血糖值，非血糖类预警为 null
 * @param status    状态：NEW / READ / HANDLED
 * @param createdAt 创建时间
 */
public record AlertVO(Long id,
                      String alertType,
                      String severity,
                      String title,
                      String message,
                      BigDecimal value,
                      String status,
                      LocalDateTime createdAt) {
}
