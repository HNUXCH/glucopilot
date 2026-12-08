package com.glucopilot.file;

import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.exception.BizException;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 图片上传与访问。
 *
 * <p>{@code POST /api/v1/files} 需要登录（患者或管理员）；
 * {@code GET /api/v1/files/**} 允许匿名——浏览器的 {@code <img>} 标签带不了自定义头，
 * 安全性靠「键不可预测（UUID）+ 只允许图片 + 响应头 nosniff」保证，这也是对象存储的通行做法。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/files")
public class FileController {

    private final FileService fileService;

    public FileController(FileService fileService) {
        this.fileService = fileService;
    }

    /** 上传一张图片，返回可直接展示的相对地址。 */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Object>> upload(@RequestParam("file") MultipartFile file) {
        String url = fileService.upload(file);
        return ApiResponse.ok(Map.of(
                "url", url,
                "size", file.getSize()));
    }

    /** 按 {@code yyyy/MM/uuid.ext} 读取图片。 */
    @GetMapping("/{year}/{month}/{name}")
    public ResponseEntity<byte[]> read(
            @PathVariable String year,
            @PathVariable String month,
            @PathVariable String name) {
        String key = year + "/" + month + "/" + name;
        FileAsset asset = fileService.load(key);
        byte[] bytes = fileService.readBytes(key);
        if (asset == null || bytes == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        MediaType type = "image/png".equals(asset.getContentType())
                ? MediaType.IMAGE_PNG
                : MediaType.IMAGE_JPEG;
        return ResponseEntity.ok()
                .contentType(type)
                // 文件名含 UUID 且内容不变，可以长缓存
                .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(365)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .body(bytes);
    }
}
