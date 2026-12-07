package com.glucopilot.common.web;

import org.slf4j.MDC;

/**
 * 链路追踪 ID 持有器。基于 MDC，保证同一请求的日志可串联。
 *
 * <p>生产环境可切换为 SkyWalking / OpenTelemetry，此处保留最小实现。</p>
 */
public final class TraceIds {

    public static final String MDC_KEY = "traceId";

    private TraceIds() {
    }

    public static String current() {
        String id = MDC.get(MDC_KEY);
        return id == null ? "-" : id;
    }

    public static void set(String traceId) {
        MDC.put(MDC_KEY, traceId);
    }

    public static void clear() {
        MDC.remove(MDC_KEY);
    }
}
