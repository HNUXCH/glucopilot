package com.glucopilot.alert.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import lombok.Data;

/**
 * 测糖提醒（原小程序「测血糖闹钟」）。
 */
@Data
@TableName("reminder")
public class Reminder {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long patientId;

    private String label;

    private LocalTime remindTime;

    /** 星期集合，逗号分隔，1=周一 ... 7=周日 */
    private String weekdays;

    private Integer enabled;

    private LocalDate lastFired;

    private LocalDateTime createdAt;
}
