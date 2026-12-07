package com.glucopilot.patient.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 患者（原「智糖精灵小程序」用户）。
 *
 * <p>一名患者在同一时刻至多绑定一台血糖仪，绑定关系记录在 {@code patient_device} 流水与
 * {@code device.bound_patient_id} 上。</p>
 */
@Data
@TableName("patient")
public class Patient {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 小程序 openId，演示环境下作为唯一登录凭证 */
    private String openId;

    private String phone;

    private String nickname;

    private String avatar;

    /** 0 未知 1 男 2 女 */
    private Integer gender;

    private Integer birthYear;

    private BigDecimal heightCm;

    private BigDecimal weightKg;

    /** T1 / T2 / GDM / PREDIABETES */
    private String diabetesType;

    private LocalDate diagnosedAt;

    /** 目标血糖区间下限（mmol/L） */
    private BigDecimal targetLow;

    /** 目标血糖区间上限（mmol/L） */
    private BigDecimal targetHigh;

    private Integer pointsBalance;

    private String city;

    /** ACTIVE / DISABLED */
    private String status;

    private LocalDateTime lastActiveAt;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer deleted;
}
