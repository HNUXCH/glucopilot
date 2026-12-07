package com.glucopilot.common.web;

import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.exception.BizException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 服务间内部接口鉴权。
 *
 * <p>Python AI 服务回调 Java 的 Tool API 时，需携带共享密钥 {@code X-Internal-Token}。
 * 生产环境建议替换为 mTLS 或 KMS 签发的一次性凭证。</p>
 */
@Component
public class InternalTokenInterceptor implements HandlerInterceptor {

    public static final String HEADER = "X-Internal-Token";

    private final String expectedToken;

    public InternalTokenInterceptor(@Value("${app.internal.token}") String expectedToken) {
        this.expectedToken = expectedToken;
    }

    @Override
    public boolean preHandle(@NonNull HttpServletRequest request,
                             @NonNull HttpServletResponse response,
                             @NonNull Object handler) {
        String token = request.getHeader(HEADER);
        if (!StringUtils.hasText(token) || !expectedToken.equals(token)) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "内部调用凭证无效");
        }
        return true;
    }
}
