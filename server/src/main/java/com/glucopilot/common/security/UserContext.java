package com.glucopilot.common.security;

import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.exception.BizException;

/**
 * 当前请求的调用方上下文（ThreadLocal）。
 *
 * <p>由 {@link JwtAuthFilter} 写入、在请求结束时清理，避免线程复用污染。</p>
 */
public final class UserContext {

    private static final ThreadLocal<AuthPrincipal> HOLDER = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(AuthPrincipal principal) {
        HOLDER.set(principal);
    }

    public static AuthPrincipal get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }

    /** 获取当前患者 ID，非患者端调用直接抛 403。 */
    public static Long requirePatientId() {
        AuthPrincipal p = HOLDER.get();
        if (p == null || !p.isPatient()) {
            throw new BizException(ErrorCode.FORBIDDEN, "该接口仅限患者端访问");
        }
        return p.id();
    }

    /** 获取当前管理员 ID。 */
    public static Long requireAdminId() {
        AuthPrincipal p = HOLDER.get();
        if (p == null || !p.isAdmin()) {
            throw new BizException(ErrorCode.FORBIDDEN, "该接口仅限运营端访问");
        }
        return p.id();
    }

    public static String currentName() {
        AuthPrincipal p = HOLDER.get();
        return p == null ? "anonymous" : p.name();
    }
}
