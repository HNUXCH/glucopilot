package com.glucopilot.admin.dto;

import java.io.Serializable;

/**
 * 设备状态分布。
 *
 * @param status 设备状态：UNBOUND / ONLINE / OFFLINE / FAULT / MAINTENANCE
 * @param count  设备数
 */
public record StatusCountVO(String status, long count) implements Serializable {

    private static final long serialVersionUID = 1L;
}
