package com.glucopilot.alert.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 新增 / 更新测糖提醒请求。
 *
 * <p>{@code remindTime} 采用字符串接收并手动解析为 {@link java.time.LocalTime}，
 * 这样格式错误时可以返回中文业务提示，而不是笼统的「请求体无法解析」。</p>
 *
 * @param label      提醒名称，必填，最长 64 字符
 * @param remindTime 提醒时间，格式严格为 {@code HH:mm}
 * @param weekdays   生效星期，逗号分隔的 1-7，例如 {@code 1,2,3}；为空表示每天
 * @param enabled    是否启用，仅更新时生效；为空表示保持原值
 */
public record ReminderUpsertReq(
        @NotBlank(message = "提醒名称不能为空")
        @Size(max = 64, message = "提醒名称不能超过 64 个字符")
        String label,

        @NotBlank(message = "提醒时间不能为空")
        @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "提醒时间格式必须为 HH:mm，例如 07:00")
        String remindTime,

        @Pattern(regexp = "^[1-7](,[1-7])*$", message = "生效星期只能是 1-7，并使用英文逗号分隔，例如 1,2,3")
        String weekdays,

        Boolean enabled) {
}
