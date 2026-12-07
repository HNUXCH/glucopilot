package com.glucopilot.glucose.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.glucopilot.glucose.entity.GlucoseReading;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface GlucoseReadingMapper extends BaseMapper<GlucoseReading> {

    /**
     * 批量插入血糖记录。
     *
     * <p>演示数据初始化与设备批量补报场景下，逐条 insert 会产生几千次往返；
     * 这里用多值 INSERT 把往返次数降低两个数量级（H2 / MySQL 均支持）。</p>
     */
    @Insert("""
            <script>
            INSERT INTO glucose_reading
              (patient_id, device_id, glucose_value, measured_at, period, source, level, note, created_at, deleted)
            VALUES
            <foreach collection="list" item="r" separator=",">
              (#{r.patientId}, #{r.deviceId}, #{r.value}, #{r.measuredAt}, #{r.period},
               #{r.source}, #{r.level}, #{r.note}, #{r.createdAt}, 0)
            </foreach>
            </script>
            """)
    int insertBatch(@Param("list") List<GlucoseReading> list);

    /** 按天聚合：日期、均值、最低、最高、条数、空腹均值、餐后均值。 */
    @Select("""
            SELECT CAST(measured_at AS DATE) AS stat_day,
                   AVG(glucose_value) AS avg_value,
                   MIN(glucose_value) AS min_value,
                   MAX(glucose_value) AS max_value,
                   COUNT(*)   AS cnt,
                   AVG(CASE WHEN period = 'FASTING' THEN glucose_value END) AS fasting_avg,
                   AVG(CASE WHEN period IN ('BREAKFAST_2H','LUNCH_2H','DINNER_2H') THEN glucose_value END) AS pp_avg
            FROM glucose_reading
            WHERE patient_id = #{patientId} AND deleted = 0
              AND measured_at >= #{from} AND measured_at < #{to}
            GROUP BY CAST(measured_at AS DATE)
            ORDER BY stat_day
            """)
    List<Map<String, Object>> aggregateByDay(@Param("patientId") Long patientId,
                                             @Param("from") LocalDateTime from,
                                             @Param("to") LocalDateTime to);

    /** 按小时聚合（24 小时血糖分布）。 */
    @Select("""
            SELECT EXTRACT(HOUR FROM measured_at) AS hour_of_day,
                   AVG(glucose_value) AS avg_value,
                   COUNT(*)   AS cnt
            FROM glucose_reading
            WHERE patient_id = #{patientId} AND deleted = 0
              AND measured_at >= #{from} AND measured_at < #{to}
            GROUP BY EXTRACT(HOUR FROM measured_at)
            ORDER BY hour_of_day
            """)
    List<Map<String, Object>> aggregateByHour(@Param("patientId") Long patientId,
                                              @Param("from") LocalDateTime from,
                                              @Param("to") LocalDateTime to);

    /** 按测量时段聚合。 */
    @Select("""
            SELECT period, AVG(glucose_value) AS avg_value, COUNT(*) AS cnt
            FROM glucose_reading
            WHERE patient_id = #{patientId} AND deleted = 0
              AND measured_at >= #{from} AND measured_at < #{to}
            GROUP BY period
            """)
    List<Map<String, Object>> aggregateByPeriod(@Param("patientId") Long patientId,
                                                @Param("from") LocalDateTime from,
                                                @Param("to") LocalDateTime to);

    /** 统计达标/偏低/偏高条数。 */
    @Select("""
            SELECT level, COUNT(*) AS cnt
            FROM glucose_reading
            WHERE patient_id = #{patientId} AND deleted = 0
              AND measured_at >= #{from} AND measured_at < #{to}
            GROUP BY level
            """)
    List<Map<String, Object>> countByLevel(@Param("patientId") Long patientId,
                                           @Param("from") LocalDateTime from,
                                           @Param("to") LocalDateTime to);

    /**
     * 取最近 N 条记录，用于 AI 上下文与趋势预测。
     *
     * <p>显式列出列名并给血糖值起别名 {@code value}：MyBatis 的自动映射按「列名 ->
     * 属性名」匹配，{@code glucose_value} 不会自动映射到属性 {@code value}。</p>
     */
    @Select("""
            SELECT id, patient_id, device_id, glucose_value AS value, measured_at,
                   period, source, level, note, created_at, deleted
            FROM glucose_reading
            WHERE patient_id = #{patientId} AND deleted = 0
            ORDER BY measured_at DESC
            LIMIT #{limit}
            """)
    List<GlucoseReading> selectRecent(@Param("patientId") Long patientId, @Param("limit") int limit);

    /** 全平台血糖分布（管理端看板）。 */
    @Select("""
            SELECT
              SUM(CASE WHEN glucose_value < 3.9 THEN 1 ELSE 0 END)              AS low_cnt,
              SUM(CASE WHEN glucose_value >= 3.9 AND glucose_value <= 10.0 THEN 1 ELSE 0 END) AS in_range_cnt,
              SUM(CASE WHEN glucose_value > 10.0 THEN 1 ELSE 0 END)             AS high_cnt,
              COUNT(*) AS total
            FROM glucose_reading
            WHERE deleted = 0 AND measured_at >= #{from}
            """)
    Map<String, Object> globalDistribution(@Param("from") LocalDateTime from);

    /** 异常率最高的患者 TOP N。 */
    @Select("""
            SELECT patient_id, COUNT(*) AS abnormal_cnt, AVG(glucose_value) AS avg_value
            FROM glucose_reading
            WHERE deleted = 0 AND measured_at >= #{from} AND level <> 'IN_RANGE'
            GROUP BY patient_id
            ORDER BY abnormal_cnt DESC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> topAbnormalPatients(@Param("from") LocalDateTime from, @Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM glucose_reading WHERE deleted = 0 AND measured_at >= #{from}")
    long countSince(@Param("from") LocalDateTime from);

    @Select("SELECT MAX(measured_at) FROM glucose_reading WHERE patient_id = #{patientId} AND deleted = 0")
    LocalDateTime lastMeasuredAt(@Param("patientId") Long patientId);

    @Select("SELECT AVG(glucose_value) FROM glucose_reading WHERE patient_id = #{patientId} AND deleted = 0 AND measured_at >= #{from}")
    BigDecimal avgSince(@Param("patientId") Long patientId, @Param("from") LocalDateTime from);

    /**
     * 只取血糖值列做统计。
     *
     * <p>注意不要用 {@code LambdaQueryWrapper.select(GlucoseReading::getValue)}：
     * MyBatis-Plus 在「列名 != 属性名」时会自动追加 {@code AS value} 别名，
     * 而 VALUE 是 H2 的保留字，会直接导致语法错误。用显式投影更安全也更快。</p>
     */
    @Select("""
            SELECT glucose_value FROM glucose_reading
            WHERE patient_id = #{patientId} AND deleted = 0
              AND measured_at >= #{from} AND measured_at < #{to}
            """)
    List<BigDecimal> selectValues(@Param("patientId") Long patientId,
                                  @Param("from") LocalDateTime from,
                                  @Param("to") LocalDateTime to);

    @Select("""
            SELECT glucose_value FROM glucose_reading
            WHERE patient_id = #{patientId} AND deleted = 0 AND period = #{period}
              AND measured_at >= #{from} AND measured_at < #{to}
            """)
    List<BigDecimal> selectValuesByPeriod(@Param("patientId") Long patientId,
                                          @Param("period") String period,
                                          @Param("from") LocalDateTime from,
                                          @Param("to") LocalDateTime to);

    // ==================================================================
    // 运营端：全平台（跨患者）聚合
    // 运营看板看的是「所有患者」的整体情况，与患者端「我自己的数据」是两套语义，
    // 因此单独提供不带 patient_id 的查询，避免运营账号去调用患者域接口。
    // ==================================================================

    @Select("""
            SELECT glucose_value FROM glucose_reading
            WHERE deleted = 0 AND measured_at >= #{from} AND measured_at < #{to}
            """)
    List<BigDecimal> selectAllValues(@Param("from") LocalDateTime from,
                                     @Param("to") LocalDateTime to);

    @Select("""
            SELECT glucose_value FROM glucose_reading
            WHERE deleted = 0 AND period = #{period}
              AND measured_at >= #{from} AND measured_at < #{to}
            """)
    List<BigDecimal> selectAllValuesByPeriod(@Param("period") String period,
                                             @Param("from") LocalDateTime from,
                                             @Param("to") LocalDateTime to);

    @Select("""
            SELECT CAST(measured_at AS DATE) AS stat_day,
                   AVG(glucose_value) AS avg_value,
                   MIN(glucose_value) AS min_value,
                   MAX(glucose_value) AS max_value,
                   COUNT(*)   AS cnt,
                   AVG(CASE WHEN period = 'FASTING' THEN glucose_value END) AS fasting_avg,
                   AVG(CASE WHEN period IN ('BREAKFAST_2H','LUNCH_2H','DINNER_2H') THEN glucose_value END) AS pp_avg
            FROM glucose_reading
            WHERE deleted = 0 AND measured_at >= #{from} AND measured_at < #{to}
            GROUP BY CAST(measured_at AS DATE)
            ORDER BY stat_day
            """)
    List<Map<String, Object>> aggregateAllByDay(@Param("from") LocalDateTime from,
                                                @Param("to") LocalDateTime to);

    @Select("""
            SELECT EXTRACT(HOUR FROM measured_at) AS hour_of_day,
                   AVG(glucose_value) AS avg_value,
                   COUNT(*)   AS cnt,
                   SUM(CASE WHEN glucose_value > 10.0 THEN 1 ELSE 0 END) AS high_cnt
            FROM glucose_reading
            WHERE deleted = 0 AND measured_at >= #{from} AND measured_at < #{to}
            GROUP BY EXTRACT(HOUR FROM measured_at)
            ORDER BY hour_of_day
            """)
    List<Map<String, Object>> aggregateAllByHour(@Param("from") LocalDateTime from,
                                                 @Param("to") LocalDateTime to);

    @Select("""
            SELECT period, AVG(glucose_value) AS avg_value, COUNT(*) AS cnt,
                   SUM(CASE WHEN glucose_value >= 3.9 AND glucose_value <= 10.0 THEN 1 ELSE 0 END) AS in_range_cnt
            FROM glucose_reading
            WHERE deleted = 0 AND measured_at >= #{from} AND measured_at < #{to}
            GROUP BY period
            """)
    List<Map<String, Object>> aggregateAllByPeriod(@Param("from") LocalDateTime from,
                                                   @Param("to") LocalDateTime to);

    /** 统计窗口内有记录的患者数，用于运营端「覆盖患者」指标。 */
    @Select("""
            SELECT COUNT(DISTINCT patient_id) FROM glucose_reading
            WHERE deleted = 0 AND measured_at >= #{from} AND measured_at < #{to}
            """)
    long countDistinctPatients(@Param("from") LocalDateTime from,
                               @Param("to") LocalDateTime to);
}
