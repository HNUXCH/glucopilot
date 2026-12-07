package com.glucopilot.system.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 更新系统配置请求。
 *
 * @param value 新的配置值
 */
public record ConfigUpdateReq(
        @NotBlank(message = "配置值不能为空")
        @Size(max = 500, message = "配置值不能超过 500 个字符")
        String value) {
}
