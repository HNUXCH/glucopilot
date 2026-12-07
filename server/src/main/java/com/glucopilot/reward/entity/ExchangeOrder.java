package com.glucopilot.reward.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

@Data
@TableName("exchange_order")
public class ExchangeOrder {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String orderNo;

    private Long patientId;

    private Long itemId;

    private String itemName;

    private Integer pointsCost;

    private Integer quantity;

    /** CREATED / SHIPPED / COMPLETED / CANCELLED */
    private String status;

    private String receiver;

    private String phone;

    private String address;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
