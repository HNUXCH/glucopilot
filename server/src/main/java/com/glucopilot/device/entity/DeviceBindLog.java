package com.glucopilot.device.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 设备绑定流水。用于审计「谁在什么时候绑定了哪台设备」。
 */
@Data
@TableName("device_bind_log")
public class DeviceBindLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long deviceId;

    private Long patientId;

    /** BIND / UNBIND / ADMIN_UNBIND */
    private String action;

    private String operator;

    private LocalDateTime createdAt;
}
