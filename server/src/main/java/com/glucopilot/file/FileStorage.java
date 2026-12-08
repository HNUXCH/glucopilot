package com.glucopilot.file;

/**
 * 文件存储抽象。
 *
 * <p>业务层只依赖这个接口，因此从本地磁盘切到对象存储（OSS / S3 / MinIO）时，
 * 只需要新增一个实现类，Controller 与 Service 不用改。</p>
 */
public interface FileStorage {

    /**
     * 写入文件。
     *
     * @param data      文件内容（已校验、已重编码）
     * @param extension 不含点的扩展名，如 {@code jpg}
     * @return 存储键，形如 {@code 2026/12/3f2a...c1.jpg}
     */
    String store(byte[] data, String extension);

    /** 读取文件内容；不存在时返回 {@code null}。 */
    byte[] load(String key);

    /** 是否存在。 */
    boolean exists(String key);
}
