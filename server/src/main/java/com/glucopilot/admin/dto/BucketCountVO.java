package com.glucopilot.admin.dto;

import java.io.Serializable;

/**
 * 血糖分布分桶计数。
 *
 * @param bucket 分桶名称：{@code <3.9} / {@code 3.9-10.0} / {@code >10.0}
 * @param count  记录数
 */
public record BucketCountVO(String bucket, long count) implements Serializable {

    private static final long serialVersionUID = 1L;
}
