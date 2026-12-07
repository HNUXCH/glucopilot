package com.glucopilot.alert.dto;

import java.time.LocalTime;

/**
 * 测糖提醒视图对象。
 *
 * <p>{@code remindTime} 由全局 Jackson 配置序列化为 {@code HH:mm}，
 * {@code enabled} 由数据库的 0/1 转换为布尔值，与前端契约一致。</p>
 *
 * @param id         提醒 ID
 * @param label      提醒名称
 * @param remindTime 提醒时间
 * @param weekdays   生效星期，逗号分隔，1=周一 ... 7=周日
 * @param enabled    是否启用
 */
public record ReminderVO(Long id,
                         String label,
                         LocalTime remindTime,
                         String weekdays,
                         Boolean enabled) {
}
