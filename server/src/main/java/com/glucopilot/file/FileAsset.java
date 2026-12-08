package com.glucopilot.file;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 文件元数据。
 *
 * <p>磁盘上只有字节，业务上需要知道「谁传的、多大、什么类型、什么时候」——
 * 这些既用于审计，也用于后续的清理与去重。</p>
 */
@Data
@TableName("file_asset")
public class FileAsset {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 存储键（相对路径），全局唯一 */
    private String fileKey;

    /** 原始文件名，仅用于展示与排查，不参与落盘路径 */
    private String originalName;

    /** 重编码后的真实类型：image/jpeg 或 image/png */
    private String contentType;

    private Long sizeBytes;

    /** 内容哈希，相同内容只存一份 */
    private String sha256;

    /** 上传者类型：PATIENT / ADMIN */
    private String uploaderType;

    private Long uploaderId;

    private LocalDateTime createdAt;
}
