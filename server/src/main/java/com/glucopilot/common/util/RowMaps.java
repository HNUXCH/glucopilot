package com.glucopilot.common.util;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 聚合查询结果行访问工具。
 *
 * <p>H2 与 MySQL 对未加引号的列别名大小写处理不同（H2 默认转大写、MySQL 保留原样），
 * 这里统一做大小写无关取值，保证同一份代码在两个数据库上都能跑。</p>
 */
public final class RowMaps {

    private RowMaps() {
    }

    public static Object get(Map<String, Object> row, String key) {
        if (row == null || row.isEmpty()) {
            return null;
        }
        Object value = row.get(key);
        if (value != null) {
            return value;
        }
        value = row.get(key.toUpperCase());
        if (value != null) {
            return value;
        }
        value = row.get(key.toLowerCase());
        if (value != null) {
            return value;
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue();
            }
        }
        return null;
    }

    public static double dbl(Map<String, Object> row, String key, double defaultValue) {
        Object v = get(row, key);
        if (v == null) {
            return defaultValue;
        }
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return Double.parseDouble(v.toString());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    public static double dblRounded(Map<String, Object> row, String key, int scale, double defaultValue) {
        Object v = get(row, key);
        if (v == null) {
            return defaultValue;
        }
        double raw = v instanceof Number n ? n.doubleValue() : Double.parseDouble(v.toString());
        return BigDecimal.valueOf(raw).setScale(scale, java.math.RoundingMode.HALF_UP).doubleValue();
    }

    public static int integer(Map<String, Object> row, String key, int defaultValue) {
        Object v = get(row, key);
        if (v == null) {
            return defaultValue;
        }
        if (v instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(v.toString());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    public static long lng(Map<String, Object> row, String key, long defaultValue) {
        Object v = get(row, key);
        if (v == null) {
            return defaultValue;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(v.toString());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    public static String str(Map<String, Object> row, String key, String defaultValue) {
        Object v = get(row, key);
        return v == null ? defaultValue : v.toString();
    }

    /** 兼容 H2 返回 Timestamp / java.sql.Date 与 MySQL 返回 LocalDate 的差异。 */
    public static LocalDate date(Map<String, Object> row, String key) {
        Object v = get(row, key);
        if (v == null) {
            return null;
        }
        if (v instanceof LocalDate d) {
            return d;
        }
        if (v instanceof java.sql.Date d) {
            return d.toLocalDate();
        }
        if (v instanceof Timestamp ts) {
            return ts.toLocalDateTime().toLocalDate();
        }
        if (v instanceof LocalDateTime dt) {
            return dt.toLocalDate();
        }
        return LocalDate.parse(v.toString().substring(0, 10));
    }

    public static BigDecimal decimal(Map<String, Object> row, String key) {
        Object v = get(row, key);
        if (v == null) {
            return null;
        }
        if (v instanceof BigDecimal d) {
            return d;
        }
        if (v instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        return new BigDecimal(v.toString());
    }
}
