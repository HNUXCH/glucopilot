package com.glucopilot.glucose.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 血糖记录。
 */
@Data
@TableName("glucose_reading")
public class GlucoseReading {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long patientId;

    private Long deviceId;

    /** 血糖值 mmol/L，保留 1 位小数。列名避开 H2 保留字 {@code value} */
    @TableField("glucose_value")
    private BigDecimal value;

    private LocalDateTime measuredAt;

    /** FASTING / BREAKFAST_2H / LUNCH_2H / DINNER_2H / BEDTIME / NIGHT / RANDOM */
    private String period;

    /** DEVICE（设备上报）/ MANUAL（手动录入） */
    private String source;

    /** LOW / IN_RANGE / HIGH / VERY_HIGH，冗余存储便于查询与统计 */
    private String level;

    private String note;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableLogic
    private Integer deleted;
}
