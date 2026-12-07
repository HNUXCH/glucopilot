package com.glucopilot.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 运营操作审计日志。
 */
@Data
@TableName("audit_log")
public class AuditLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** ADMIN / PATIENT / SYSTEM */
    private String actorType;

    private Long actorId;

    private String actorName;

    /** 例如 POST_APPROVE、DEVICE_DELETE */
    private String action;

    private String resource;

    private String detail;

    private String ip;

    private String traceId;

    private LocalDateTime createdAt;
}
