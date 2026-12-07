package com.glucopilot.admin.mapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 运营看板聚合查询。
 *
 * <p>设计约束：</p>
 * <ul>
 *   <li>直接查询业务表，不依赖患者 / 设备 / 血糖 / AI 等模块的 Service，
 *       避免跨模块循环依赖，也保证看板 SQL 可独立优化；</li>
 *   <li>只使用 H2(MODE=MySQL) 与 MySQL 8 共同支持的语法：
 *       {@code CAST(x AS DATE)}、{@code CASE WHEN}、{@code LIMIT}；</li>
 *   <li>所有时间窗口由 Java 侧计算好 {@code from} 再传入，SQL 中不使用
 *       {@code DATE_SUB} / {@code DATEADD} / {@code NOW()} 等方言函数；</li>
 *   <li>血糖值列名为 {@code glucose_value}，避免 H2 将 {@code VALUE} 视为保留字。</li>
 * </ul>
 */
@Mapper
public interface DashboardMapper {

    /** 患者总数（未逻辑删除）。 */
    @Select("SELECT COUNT(*) FROM patient WHERE deleted = 0")
    long patientTotal();

    /** 指定时间之后新增的患者数。 */
    @Select("SELECT COUNT(*) FROM patient WHERE deleted = 0 AND created_at >= #{from}")
    long patientNewSince(@Param("from") LocalDateTime from);

    /**
     * 患者增长趋势：按天分组。
     *
     * <p>{@code CAST(... AS DATE)} 在 H2 下可能返回 {@link java.sql.Date} 或
     * {@link java.sql.Timestamp}，统一由 Service 层做类型兼容。</p>
     */
    @Select("""
            SELECT CAST(created_at AS DATE) AS stat_day, COUNT(*) AS cnt
            FROM patient
            WHERE deleted = 0 AND created_at >= #{from}
            GROUP BY CAST(created_at AS DATE)
            ORDER BY stat_day
            """)
    List<Map<String, Object>> patientTrend(@Param("from") LocalDateTime from);

    /** 设备总数（未逻辑删除）。 */
    @Select("SELECT COUNT(*) FROM device WHERE deleted = 0")
    long deviceTotal();

    /** 在线设备数。 */
    @Select("SELECT COUNT(*) FROM device WHERE deleted = 0 AND status = 'ONLINE'")
    long deviceOnline();

    /** 故障设备数，对应运维告警。 */
    @Select("SELECT COUNT(*) FROM device WHERE deleted = 0 AND status = 'FAULT'")
    long deviceFault();

    /** 设备状态分布。 */
    @Select("""
            SELECT status, COUNT(*) AS cnt
            FROM device
            WHERE deleted = 0
            GROUP BY status
            ORDER BY status
            """)
    List<Map<String, Object>> deviceStatusDistribution();

    /** 指定时间之后的血糖记录数。 */
    @Select("""
            SELECT COUNT(*)
            FROM glucose_reading
            WHERE deleted = 0 AND measured_at >= #{from}
            """)
    long readingCountSince(@Param("from") LocalDateTime from);

    /** 血糖记录趋势：按测量日期分组。 */
    @Select("""
            SELECT CAST(measured_at AS DATE) AS stat_day, COUNT(*) AS cnt
            FROM glucose_reading
            WHERE deleted = 0 AND measured_at >= #{from}
            GROUP BY CAST(measured_at AS DATE)
            ORDER BY stat_day
            """)
    List<Map<String, Object>> readingTrend(@Param("from") LocalDateTime from);

    /** 指定时间之后的预警数。 */
    @Select("SELECT COUNT(*) FROM health_alert WHERE created_at >= #{from}")
    long alertCountSince(@Param("from") LocalDateTime from);

    /** 预警趋势：按创建日期分组。 */
    @Select("""
            SELECT CAST(created_at AS DATE) AS stat_day, COUNT(*) AS cnt
            FROM health_alert
            WHERE created_at >= #{from}
            GROUP BY CAST(created_at AS DATE)
            ORDER BY stat_day
            """)
    List<Map<String, Object>> alertTrend(@Param("from") LocalDateTime from);

    /** 指定时间之后的患者提问数（AI 消息中 role='user' 的消息）。 */
    @Select("""
            SELECT COUNT(*)
            FROM ai_message
            WHERE role = 'user' AND created_at >= #{from}
            """)
    long aiChatCountSince(@Param("from") LocalDateTime from);

    /** AI 对话趋势：按消息创建日期分组，仅统计患者提问。 */
    @Select("""
            SELECT CAST(created_at AS DATE) AS stat_day, COUNT(*) AS cnt
            FROM ai_message
            WHERE role = 'user' AND created_at >= #{from}
            GROUP BY CAST(created_at AS DATE)
            ORDER BY stat_day
            """)
    List<Map<String, Object>> aiChatTrend(@Param("from") LocalDateTime from);

    /**
     * 血糖三档分布：低血糖（&lt;3.9）、达标（3.9~10.0）、高血糖（&gt;10.0）。
     *
     * <p>无数据时 SUM 返回 NULL，Service 层按 0 处理。</p>
     */
    @Select("""
            SELECT
              SUM(CASE WHEN glucose_value < 3.9 THEN 1 ELSE 0 END)                       AS low_cnt,
              SUM(CASE WHEN glucose_value >= 3.9 AND glucose_value <= 10.0 THEN 1 ELSE 0 END)  AS in_range_cnt,
              SUM(CASE WHEN glucose_value > 10.0 THEN 1 ELSE 0 END)                      AS high_cnt
            FROM glucose_reading
            WHERE deleted = 0 AND measured_at >= #{from}
            """)
    Map<String, Object> glucoseDistribution(@Param("from") LocalDateTime from);

    /**
     * 平均 TIR（Time In Range）：血糖值落在 3.9~10.0 mmol/L 的比例，0~1。
     */
    @Select("""
            SELECT AVG(CASE WHEN glucose_value BETWEEN 3.9 AND 10.0 THEN 1.0 ELSE 0 END) AS tir
            FROM glucose_reading
            WHERE deleted = 0 AND measured_at >= #{from}
            """)
    Double avgTir(@Param("from") LocalDateTime from);

    /**
     * 异常血糖次数最多的患者 TOP N。
     *
     * <p>先用窗口内全部记录计算 TIR，再筛出至少有一次异常的患者：
     * 异常次数按 {@code level <> 'IN_RANGE'} 统计，TIR 仍按全部记录计算。</p>
     */
    @Select("""
            SELECT r.patient_id                         AS patient_id,
                   p.nickname                           AS nickname,
                   SUM(CASE WHEN r.level <> 'IN_RANGE' THEN 1 ELSE 0 END) AS abnormal_cnt,
                   AVG(CASE WHEN r.glucose_value BETWEEN 3.9 AND 10.0 THEN 1.0 ELSE 0 END) AS tir
            FROM glucose_reading r
            JOIN patient p ON p.id = r.patient_id AND p.deleted = 0
            WHERE r.deleted = 0 AND r.measured_at >= #{from}
            GROUP BY r.patient_id, p.nickname
            HAVING SUM(CASE WHEN r.level <> 'IN_RANGE' THEN 1 ELSE 0 END) > 0
            ORDER BY abnormal_cnt DESC, r.patient_id ASC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> topAbnormalPatients(@Param("from") LocalDateTime from,
                                                  @Param("limit") int limit);

    /** 待审核帖子数。 */
    @Select("SELECT COUNT(*) FROM post WHERE deleted = 0 AND status = 'PENDING'")
    long postPendingCount();
}
