package com.glucopilot.reward.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 积分流水。所有积分变动必须留下流水，保证可对账。
 */
@Data
@TableName("points_record")
public class PointsRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long patientId;

    /** 变动值，正数增加，负数扣减 */
    private Integer changeAmount;

    private Integer balanceAfter;

    /** RECORD_GLUCOSE / DAILY_CHECKIN / POST_CREATED / EXCHANGE / ADMIN_ADJUST */
    private String eventType;

    /** 幂等键：同一业务单号只允许记一次积分 */
    private String bizId;

    private String remark;

    private LocalDateTime createdAt;
}
