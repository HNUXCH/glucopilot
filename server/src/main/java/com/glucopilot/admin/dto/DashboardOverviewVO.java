package com.glucopilot.admin.dto;

import java.io.Serializable;

/**
 * 运营看板核心指标，字段与 {@code docs/api.md} 第 8.1 节 overview 结构一致。
 *
 * @param patientTotal    患者总数
 * @param patientNewToday 今日新增患者
 * @param deviceTotal     设备总数
 * @param deviceOnline    在线设备数
 * @param deviceFault     故障设备数
 * @param readingToday    今日血糖记录数
 * @param postPending     待审核帖子数
 * @param aiChatToday     今日 AI 提问数
 * @param abnormalRate    近 7 天异常血糖占比（0~1）
 * @param tirAvg          近 7 天平均 TIR（0~1）
 */
public record DashboardOverviewVO(long patientTotal,
                                  long patientNewToday,
                                  long deviceTotal,
                                  long deviceOnline,
                                  long deviceFault,
                                  long readingToday,
                                  long postPending,
                                  long aiChatToday,
                                  double abnormalRate,
                                  double tirAvg) implements Serializable {

    private static final long serialVersionUID = 1L;
}
