package com.glucopilot.common.event;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 血糖记录落库后发布的领域事件。
 *
 * <p>使用 Spring 进程内事件解耦各下游consumer：</p>
 * <ul>
 *   <li>预警模块：规则引擎判定低血糖 / 高血糖 / 快速下降；</li>
 *   <li>积分模块：按规则发放积分；</li>
 *   <li>后续可平滑替换为 RocketMQ / Kafka 消息，实现跨进程最终一致。</li>
 * </ul>
 *
 * @param patientId  患者 ID
 * @param readingId  血糖记录 ID
 * @param value      血糖值 mmol/L
 * @param level      LOW / IN_RANGE / HIGH / VERY_HIGH
 * @param period     FASTING / BREAKFAST_2H / ...
 * @param measuredAt 测量时间
 */
public record GlucoseRecordedEvent(Long patientId,
                                   Long readingId,
                                   BigDecimal value,
                                   String level,
                                   String period,
                                   LocalDateTime measuredAt) {
}
