package com.glucopilot.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.exception.BizException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 图片清洗逻辑的单元测试。
 *
 * <p>这几条用例覆盖的都是线上真会遇到的攻击面：伪装扩展名、解压炸弹、
 * 以及「重编码后是否真的丢掉了附加信息」。</p>
 */
class ImageNormalizerTest {

    private final ImageNormalizer normalizer = new ImageNormalizer(new FileProperties());

    private byte[] png(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.ORANGE);
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private byte[] jpeg(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", out);
        return out.toByteArray();
    }

    @Test
    @DisplayName("按魔数识别 PNG / JPEG")
    void detectsFormatByMagic() throws IOException {
        assertThat(normalizer.detectFormat(png(10, 10))).isEqualTo("png");
        assertThat(normalizer.detectFormat(jpeg(10, 10))).isEqualTo("jpg");
    }

    @Test
    @DisplayName("文本文件即使改名 .png 也会被拒")
    void rejectsTextPretendingToBeImage() {
        byte[] fake = "this is not an image".getBytes();
        assertThatThrownBy(() -> normalizer.detectFormat(fake))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getCode())
                .isEqualTo(ErrorCode.FILE_TYPE_NOT_ALLOWED.code());
    }

    @Test
    @DisplayName("超过像素上限的图被拒（解压炸弹防护）")
    void rejectsDecompressionBomb() throws IOException {
        FileProperties small = new FileProperties();
        small.setMaxPixels(1000);
        ImageNormalizer guard = new ImageNormalizer(small);
        byte[] image = png(100, 100); // 10000 像素 > 1000
        assertThatThrownBy(() -> guard.normalize(image, "png"))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getCode())
                .isEqualTo(ErrorCode.FILE_TOO_LARGE.code());
    }

    @Test
    @DisplayName("长边超过阈值会等比缩放")
    void scalesLargeImage() throws IOException {
        FileProperties props = new FileProperties();
        props.setMaxDimension(100);
        ImageNormalizer scaler = new ImageNormalizer(props);
        byte[] scaled = scaler.normalize(png(400, 200), "png");
        BufferedImage result = ImageIO.read(new java.io.ByteArrayInputStream(scaled));
        assertThat(result.getWidth()).isEqualTo(100);
        assertThat(result.getHeight()).isEqualTo(50);
    }

    @Test
    @DisplayName("追加在文件尾的负载在重编码后消失")
    void stripsAppendedPayload() throws IOException {
        byte[] original = png(20, 20);
        byte[] payload = "<?php system($_GET['c']); ?>".getBytes();
        byte[] tampered = new byte[original.length + payload.length];
        System.arraycopy(original, 0, tampered, 0, original.length);
        System.arraycopy(payload, 0, tampered, original.length, payload.length);

        assertThat(normalizer.detectFormat(tampered)).isEqualTo("png"); // 魔数还在，能过第一关
        byte[] cleaned = normalizer.normalize(tampered, "png");

        String asText = new String(cleaned, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertThat(asText).doesNotContain("<?php");
        assertThat(cleaned.length).isLessThan(tampered.length);
    }
}
