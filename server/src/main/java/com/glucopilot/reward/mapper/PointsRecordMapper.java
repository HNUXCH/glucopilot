package com.glucopilot.reward.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.glucopilot.reward.entity.PointsRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PointsRecordMapper extends BaseMapper<PointsRecord> {

    @Select("SELECT COUNT(*) FROM points_record WHERE patient_id = #{patientId} AND event_type = #{eventType} AND biz_id = #{bizId}")
    int countByBiz(@Param("patientId") Long patientId,
                   @Param("eventType") String eventType,
                   @Param("bizId") String bizId);
}
