package com.glucopilot.common.api;

import com.glucopilot.common.web.TraceIds;

/**
 * 统一响应包装。
 *
 * @param code    业务码，0 表示成功
 * @param message 提示信息
 * @param data    业务数据
 * @param traceId 链路追踪 ID，便于前后端联调定位
 */
public record ApiResponse<T>(int code, String message, T data, String traceId) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "ok", data, TraceIds.current());
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(0, "ok", null, TraceIds.current());
    }

    public static <T> ApiResponse<T> fail(int code, String message) {
        return new ApiResponse<>(code, message, null, TraceIds.current());
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode) {
        return fail(errorCode.code(), errorCode.message());
    }

    public static <T> ApiResponse<T> fail(ErrorCode errorCode, String message) {
        return fail(errorCode.code(), message);
    }
}
