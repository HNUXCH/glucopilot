package com.glucopilot.admin.dto;

import java.io.Serializable;
import java.time.LocalDate;

/**
 * 运营看板单日趋势。
 *
 * @param date     日期，序列化为 {@code yyyy-MM-dd}
 * @param patients 当日新增患者
 * @param readings 当日血糖记录数
 * @param alerts   当日预警数
 * @param aiChats  当日 AI 提问数
 */
public record TrendPointVO(LocalDate date,
                           long patients,
                           long readings,
                           long alerts,
                           long aiChats) implements Serializable {

    private static final long serialVersionUID = 1L;
}
