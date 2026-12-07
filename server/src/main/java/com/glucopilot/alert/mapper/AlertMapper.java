package com.glucopilot.alert.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.glucopilot.alert.entity.HealthAlert;
import com.glucopilot.glucose.entity.GlucoseReading;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AlertMapper extends BaseMapper<HealthAlert> {

    @Select("""
            SELECT alert_type, COUNT(*) AS cnt
            FROM health_alert
            WHERE created_at >= #{from}
            GROUP BY alert_type
            """)
    List<Map<String, Object>> countByType(@Param("from") LocalDateTime from);

    @Select("SELECT COUNT(*) FROM health_alert WHERE created_at >= #{from}")
    long countSince(@Param("from") LocalDateTime from);

    /**
     * 查询患者最近 N 条血糖记录，供「连续下降过快」规则使用。
     *
     * <p>显式使用 {@code glucose_value AS `value`}：数据库列名已改为
     * {@code glucose_value}，而实体属性仍叫 {@code value}，自定义 SQL 必须做别名，
     * 否则 MyBatis 自动映射不到该字段；别名用反引号包裹以兼容 H2 的保留字规则。</p>
     *
     * @param patientId 患者 ID
     * @param limit     条数
     * @return 按测量时间倒序的血糖记录
     */
    @Select("""
            SELECT id, patient_id, glucose_value AS `value`, measured_at, period, source, level
            FROM glucose_reading
            WHERE patient_id = #{patientId} AND deleted = 0
            ORDER BY measured_at DESC
            LIMIT #{limit}
            """)
    List<GlucoseReading> selectRecentReadings(@Param("patientId") Long patientId,
                                              @Param("limit") int limit);
}
