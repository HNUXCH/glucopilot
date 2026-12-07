package com.glucopilot.admin.dto;

import java.io.Serializable;

/**
 * 异常血糖高发患者 TOP N。
 *
 * @param patientId     患者 ID
 * @param nickname      患者昵称
 * @param abnormalCount 统计窗口内异常血糖次数
 * @param tir           统计窗口内 TIR（0~1，按全部记录计算）
 */
public record TopAbnormalPatientVO(Long patientId,
                                   String nickname,
                                   long abnormalCount,
                                   double tir) implements Serializable {

    private static final long serialVersionUID = 1L;
}
