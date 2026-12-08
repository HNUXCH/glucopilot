package com.glucopilot.file;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 本地磁盘存储实现。
 *
 * <p>几个安全约定：</p>
 * <ul>
 *   <li>文件名一律由服务端生成（UUID），绝不使用用户上传的原始文件名，
 *       从根本上避免 {@code ../} 穿越与特殊字符问题；</li>
 *   <li>读取时再做一次规范化前缀校验，防止脏数据导致越权读文件；</li>
 *   <li>按 {@code yyyy/MM} 分目录，避免单目录文件过多。</li>
 * </ul>
 */
@Slf4j
@Component
public class LocalFileStorage implements FileStorage {

    private static final DateTimeFormatter MONTH_FORMAT = DateTimeFormatter.ofPattern("yyyy/MM");

    private final Path root;

    public LocalFileStorage(FileProperties properties) {
        this.root = properties.getDir().toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
        } catch (IOException ex) {
            throw new UncheckedIOException("无法创建上传目录: " + root, ex);
        }
        log.info("文件存储根目录: {}", root);
    }

    @Override
    public String store(byte[] data, String extension) {
        String key = LocalDate.now().format(MONTH_FORMAT) + "/" + UUID.randomUUID().toString().replace("-", "") + "." + extension;
        Path target = resolveSafely(key);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, data);
        } catch (IOException ex) {
            throw new UncheckedIOException("写入文件失败: " + key, ex);
        }
        return key;
    }

    @Override
    public byte[] load(String key) {
        Path target = resolveSafely(key);
        if (!Files.isRegularFile(target)) {
            return null;
        }
        try {
            return Files.readAllBytes(target);
        } catch (IOException ex) {
            throw new UncheckedIOException("读取文件失败: " + key, ex);
        }
    }

    @Override
    public boolean exists(String key) {
        return Files.isRegularFile(resolveSafely(key));
    }

    private Path resolveSafely(String key) {
        Path resolved = root.resolve(key).normalize();
        if (!resolved.startsWith(root)) {
            // 只有脏数据或恶意 key 才会走到这里
            throw new IllegalArgumentException("非法的存储键: " + key);
        }
        return resolved;
    }
}
