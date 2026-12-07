package com.glucopilot.common.api;

import com.baomidou.mybatisplus.core.metadata.IPage;
import java.util.List;
import java.util.function.Function;

/**
 * 分页响应结构。
 *
 * @param records 当前页数据
 * @param total   总记录数
 * @param page    当前页码（从 1 开始）
 * @param size    每页条数
 * @param pages   总页数
 */
public record PageResult<T>(List<T> records, long total, long page, long size, long pages) {

    public static <T> PageResult<T> of(IPage<T> page) {
        return new PageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(), page.getPages());
    }

    /** 将实体分页映射为 VO 分页。 */
    public static <E, T> PageResult<T> of(IPage<E> page, Function<E, T> mapper) {
        List<T> mapped = page.getRecords().stream().map(mapper).toList();
        return new PageResult<>(mapped, page.getTotal(), page.getCurrent(), page.getSize(), page.getPages());
    }

    public static <T> PageResult<T> empty(long page, long size) {
        return new PageResult<>(List.of(), 0, page, size, 0);
    }

    public static <T> PageResult<T> ofList(List<T> records) {
        return new PageResult<>(records, records.size(), 1, records.size(), 1);
    }
}
