package com.glucopilot.common.api;

/**
 * 业务错误码。
 *
 * <p>约定：0 表示成功；4xxxx 表示客户端错误；5xxxx 表示服务端错误。</p>
 */
public enum ErrorCode {

    SUCCESS(0, "ok"),

    BAD_REQUEST(40000, "请求参数不合法"),
    VALIDATION_FAILED(40001, "参数校验失败"),
    UNAUTHORIZED(40100, "未登录或登录已过期"),
    LOGIN_FAILED(40101, "用户名或密码错误"),
    ACCOUNT_LOCKED(40102, "账号已被锁定，请稍后再试"),
    ACCOUNT_DISABLED(40103, "账号已被禁用"),
    FORBIDDEN(40300, "没有操作权限"),
    NOT_FOUND(40004, "资源不存在"),

    CONFLICT(40900, "业务冲突"),
    DEVICE_ALREADY_BOUND(40901, "该设备已被其他用户绑定"),
    PATIENT_HAS_DEVICE(40902, "当前账号已绑定设备，请先解绑"),
    DEVICE_NOT_FOUND(40903, "设备序列号不存在"),
    STOCK_NOT_ENOUGH(40904, "积分商品库存不足"),
    POINTS_NOT_ENOUGH(40905, "积分余额不足"),
    DEVICE_OFFLINE(40906, "设备当前离线，无法操作"),

    RATE_LIMITED(42900, "操作过于频繁，请稍后再试"),

    FILE_EMPTY(40010, "上传内容为空"),
    FILE_TOO_LARGE(41300, "文件超过大小限制"),
    FILE_TYPE_NOT_ALLOWED(41500, "仅支持 JPG / PNG 图片"),
    FILE_STORE_FAILED(50010, "文件存储失败"),

    INTERNAL_ERROR(50000, "服务内部错误"),
    AI_SERVICE_UNAVAILABLE(50001, "AI 服务暂时不可用"),
    ;

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int code() {
        return code;
    }

    public String message() {
        return message;
    }
}
