package com.glucopilot.file;

import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.exception.BizException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Component;

/**
 * 图片格式识别与「清洗式重编码」。
 *
 * <p>从 {@link FileService} 里拆出来，是为了让这段纯计算逻辑可以脱离
 * Spring / 存储 / 数据库单独测试 —— 它恰好也是这个模块里最容易出错的部分。</p>
 */
@Component
public class ImageNormalizer {

    private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};

    private static final String JPEG = "jpg";
    private static final String PNG = "png";

    private final FileProperties properties;

    public ImageNormalizer(FileProperties properties) {
        this.properties = properties;
        // 图片处理全程走内存，不落临时文件
        ImageIO.setUseCache(false);
    }

    /**
     * 按文件头判断真实格式。
     *
     * <p>不看扩展名也不看 Content-Type：这两者都是客户端可伪造的，
     * 只有头几个字节能反映真实内容。</p>
     *
     * @return {@code jpg} 或 {@code png}
     * @throws BizException 非 JPEG / PNG
     */
    public String detectFormat(byte[] data) {
        if (startsWith(data, PNG_MAGIC)) {
            return PNG;
        }
        if (startsWith(data, JPEG_MAGIC)) {
            return JPEG;
        }
        throw new BizException(ErrorCode.FILE_TYPE_NOT_ALLOWED);
    }

    /**
     * 解码 → 像素校验 → 超长边缩放 → 重新编码。
     *
     * <p>重编码不是为了压缩，而是为了**只保留像素**：
     * EXIF、注释段、追加在文件尾的脚本都会在「解码再编码」的过程中消失，
     * 这比单纯检查文件头更能防图片马。</p>
     */
    public byte[] normalize(byte[] raw, String format) {
        BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(raw));
        } catch (IOException ex) {
            throw new BizException(ErrorCode.FILE_TYPE_NOT_ALLOWED);
        }
        if (image == null) {
            throw new BizException(ErrorCode.FILE_TYPE_NOT_ALLOWED);
        }

        long pixels = (long) image.getWidth() * image.getHeight();
        if (pixels > properties.getMaxPixels()) {
            throw new BizException(ErrorCode.FILE_TOO_LARGE);
        }

        int longest = Math.max(image.getWidth(), image.getHeight());
        BufferedImage scaled = longest > properties.getMaxDimension()
                ? scale(image, properties.getMaxDimension())
                : image;

        boolean hasAlpha = PNG.equals(format);
        BufferedImage target = new BufferedImage(
                scaled.getWidth(), scaled.getHeight(),
                hasAlpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = target.createGraphics();
        try {
            g.drawImage(scaled, 0, 0, null);
        } finally {
            g.dispose();
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(target, hasAlpha ? PNG : JPEG, out)) {
                throw new BizException(ErrorCode.FILE_STORE_FAILED);
            }
        } catch (IOException ex) {
            throw new BizException(ErrorCode.FILE_STORE_FAILED);
        }
        return out.toByteArray();
    }

    /** 按长边等比缩放。 */
    BufferedImage scale(BufferedImage source, int maxDimension) {
        double ratio = (double) maxDimension / Math.max(source.getWidth(), source.getHeight());
        int width = Math.max(1, (int) Math.round(source.getWidth() * ratio));
        int height = Math.max(1, (int) Math.round(source.getHeight() * ratio));
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = scaled.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        return scaled;
    }

    private boolean startsWith(byte[] data, byte[] prefix) {
        if (data == null || data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
