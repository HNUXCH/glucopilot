package com.glucopilot.device.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.glucopilot.device.entity.Device;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface DeviceMapper extends BaseMapper<Device> {

    /** 按状态统计设备数量（运营看板）。 */
    @Select("SELECT status, COUNT(*) AS cnt FROM device WHERE deleted = 0 GROUP BY status")
    List<Map<String, Object>> countGroupByStatus();
}
