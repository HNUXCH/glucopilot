package com.glucopilot.file;

import java.nio.file.Path;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 文件上传配置。
 *
 * <p>默认落到本地磁盘，生产可换 OSS / S3（实现 {@link FileStorage} 即可，业务层无感知）。</p>
 */
@Data
@ConfigurationProperties(prefix = "app.upload")
public class FileProperties {

    /** 存储根目录（相对路径按服务启动目录解析） */
    private Path dir = Path.of("./data/uploads");

    /** 单文件大小上限：5 MB */
    private long maxSizeBytes = 5L * 1024 * 1024;

    /** 解码后的像素上限，防止「小体积大位图」的解压炸弹 */
    private long maxPixels = 40_000_000L;

    /** 长边上限，超过则等比缩放（控制存储与带宽） */
    private int maxDimension = 1600;

    /** 对外访问前缀，与 {@code FileController} 的映射保持一致 */
    private String publicPrefix = "/api/v1/files/";
}
