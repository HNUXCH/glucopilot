package com.glucopilot.alert.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 健康预警。来源有两类：
 * <ul>
 *   <li>规则引擎：单次低血糖/高血糖、连续下降过快、连续多日不达标、长期未测量；</li>
 *   <li>模型预测：AI 服务预测未来 2 小时低血糖风险 &gt; 阈值。</li>
 * </ul>
 */
@Data
@TableName("health_alert")
public class HealthAlert {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long patientId;

    /** HYPO / HYPER / RAPID_DROP / PREDICTED_HYPO / NO_DATA / POOR_TIR */
    private String alertType;

    /** INFO / LOW / MEDIUM / HIGH */
    private String severity;

    private String title;

    private String message;

    private Long readingId;

    @TableField("alert_value")
    private BigDecimal value;

    /** NEW / READ / HANDLED */
    private String status;

    private LocalDateTime createdAt;

    private LocalDateTime handledAt;
}
