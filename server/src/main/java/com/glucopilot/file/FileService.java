package com.glucopilot.file;

import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.exception.BizException;
import com.glucopilot.common.security.AuthPrincipal;
import com.glucopilot.common.security.UserContext;
import com.glucopilot.file.mapper.FileAssetMapper;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 图片上传服务：校验 → 清洗 → 去重 → 落盘 → 记元数据。
 *
 * <p>安全上做了四件事，缺一不可：</p>
 * <ol>
 *   <li><b>不看扩展名，看魔数</b>（{@link ImageNormalizer#detectFormat}）；</li>
 *   <li><b>重新编码</b>：解码再编码，顺带丢掉 EXIF 与图片里夹带的脚本；</li>
 *   <li><b>体积与像素双限</b>：先按字节挡，解码后再按像素挡，防解压炸弹；</li>
 *   <li><b>内容哈希去重</b>：同一张图重复上传只落一份盘。</li>
 * </ol>
 */
@Slf4j
@Service
public class FileService {

    private final FileStorage storage;
    private final FileAssetMapper assetMapper;
    private final FileProperties properties;
    private final ImageNormalizer normalizer;

    public FileService(FileStorage storage,
                       FileAssetMapper assetMapper,
                       FileProperties properties,
                       ImageNormalizer normalizer) {
        this.storage = storage;
        this.assetMapper = assetMapper;
        this.properties = properties;
        this.normalizer = normalizer;
    }

    /**
     * 上传一张图片。
     *
     * @return 可直接放进 {@code <img src>} 的相对地址
     */
    public String upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.FILE_EMPTY);
        }
        if (file.getSize() > properties.getMaxSizeBytes()) {
            throw new BizException(ErrorCode.FILE_TOO_LARGE);
        }

        byte[] raw;
        try {
            raw = file.getBytes();
        } catch (IOException ex) {
            throw new BizException(ErrorCode.FILE_STORE_FAILED);
        }

        String format = normalizer.detectFormat(raw);
        byte[] normalized = normalizer.normalize(raw, format);
        String sha256 = sha256Hex(normalized);

        // 内容相同的图只存一份：秒传，也避免用户反复重传占满磁盘
        FileAsset existing = assetMapper.selectBySha256(sha256);
        if (existing != null) {
            return properties.getPublicPrefix() + existing.getFileKey();
        }

        String key = storage.store(normalized, format);
        FileAsset asset = new FileAsset();
        asset.setFileKey(key);
        asset.setOriginalName(sanitizeName(file.getOriginalFilename()));
        asset.setContentType("png".equals(format) ? "image/png" : "image/jpeg");
        asset.setSizeBytes((long) normalized.length);
        asset.setSha256(sha256);
        AuthPrincipal principal = UserContext.get();
        asset.setUploaderType(principal == null ? "UNKNOWN" : principal.type().name());
        asset.setUploaderId(principal == null ? null : principal.id());
        asset.setCreatedAt(LocalDateTime.now());
        assetMapper.insert(asset);

        log.info("文件已保存 key={} size={} sha256={}", key, normalized.length, sha256.substring(0, 12));
        return properties.getPublicPrefix() + key;
    }

    /** 按存储键查元数据。 */
    public FileAsset load(String key) {
        return assetMapper.selectByKey(key);
    }

    /** 读取文件字节。 */
    public byte[] readBytes(String key) {
        return storage.load(key);
    }

    private String sha256Hex(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(data));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("JVM 缺少 SHA-256", ex);
        }
    }

    /** 原始文件名只用于展示，去掉路径分隔符与控制字符。 */
    private String sanitizeName(String name) {
        if (name == null || name.isBlank()) {
            return "image";
        }
        String cleaned = name.replaceAll("[\\\\/\\p{Cntrl}]", "_").trim();
        return cleaned.length() > 120 ? cleaned.substring(cleaned.length() - 120) : cleaned;
    }
}
