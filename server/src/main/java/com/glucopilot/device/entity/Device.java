package com.glucopilot.device.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 血糖仪设备。
 *
 * <p>状态机：{@code UNBOUND -> ONLINE -> OFFLINE -> FAULT -> MAINTENANCE}，
 * 解绑后回到 {@code UNBOUND}。</p>
 */
@Data
@TableName("device")
public class Device {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 设备序列号，全局唯一 */
    private String sn;

    private String model;

    private String firmwareVersion;

    /** 电量百分比 0~100 */
    private Integer battery;

    /** UNBOUND / ONLINE / OFFLINE / FAULT / MAINTENANCE */
    private String status;

    private Long boundPatientId;

    private LocalDateTime activatedAt;

    private LocalDateTime lastHeartbeatAt;

    private Long totalUploads;

    private LocalDate manufactureDate;

    private String remark;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer deleted;
}
