package com.glucopilot.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.glucopilot.ai.entity.AiFeedback;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * AI 反馈 Mapper。
 */
@Mapper
public interface AiFeedbackMapper extends BaseMapper<AiFeedback> {

    /** 按原因分组统计点踩分布（近 N 天）。 */
    @Select("""
            SELECT COALESCE(reason, 'UNKNOWN') AS reason, COUNT(*) AS cnt
              FROM ai_feedback
             WHERE rating = -1 AND created_at >= #{from}
             GROUP BY COALESCE(reason, 'UNKNOWN')
             ORDER BY cnt DESC
            """)
    List<Map<String, Object>> countNegativeByReason(@Param("from") LocalDateTime from);

    /** 近 N 天的好评/差评总数。 */
    @Select("""
            SELECT rating, COUNT(*) AS cnt
              FROM ai_feedback
             WHERE created_at >= #{from}
             GROUP BY rating
            """)
    List<Map<String, Object>> countByRating(@Param("from") LocalDateTime from);
}
