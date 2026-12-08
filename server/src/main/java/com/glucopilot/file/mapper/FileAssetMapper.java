package com.glucopilot.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.glucopilot.file.FileAsset;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 文件元数据 Mapper。
 */
@Mapper
public interface FileAssetMapper extends BaseMapper<FileAsset> {

    /** 按内容哈希查已有文件，用于秒传去重。 */
    @Select("SELECT * FROM file_asset WHERE sha256 = #{sha256} ORDER BY id ASC LIMIT 1")
    FileAsset selectBySha256(@Param("sha256") String sha256);

    /** 按存储键查。 */
    @Select("SELECT * FROM file_asset WHERE file_key = #{key} LIMIT 1")
    FileAsset selectByKey(@Param("key") String key);
}
