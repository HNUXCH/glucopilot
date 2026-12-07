package com.glucopilot.ai.support;

import com.glucopilot.ai.config.AiProperties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 轻量熔断器（CLOSED / OPEN / HALF_OPEN 三态）。
 *
 * <p>作用：当 Python AI 服务连续失败时，快速失败并走本地降级回答，
 * 避免每个请求都要等 3s 连接超时，把线程池拖垮。</p>
 *
 * <p>生产可替换为 Resilience4j，此实现保留了同样的状态机语义。</p>
 */
@Slf4j
@Component
public class AiCircuitBreaker {

    private enum State { CLOSED, OPEN, HALF_OPEN }

    private final int failureThreshold;
    private final long openDurationMillis;

    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private volatile State state = State.CLOSED;
    private final AtomicLong openUntil = new AtomicLong(0);

    public AiCircuitBreaker(AiProperties properties) {
        this.failureThreshold = properties.getCircuitFailureThreshold();
        this.openDurationMillis = properties.getCircuitOpenDuration().toMillis();
    }

    /** 是否允许发起调用。 */
    public boolean allowRequest() {
        if (state == State.CLOSED) {
            return true;
        }
        if (state == State.OPEN && System.currentTimeMillis() >= openUntil.get()) {
            state = State.HALF_OPEN;
            log.info("AI 熔断器进入半开状态，放行探测请求");
            return true;
        }
        return state == State.HALF_OPEN;
    }

    public void onSuccess() {
        consecutiveFailures.set(0);
        if (state != State.CLOSED) {
            log.info("AI 熔断器恢复为 CLOSED");
            state = State.CLOSED;
        }
    }

    public void onFailure() {
        int failures = consecutiveFailures.incrementAndGet();
        if (state == State.HALF_OPEN || failures >= failureThreshold) {
            state = State.OPEN;
            openUntil.set(System.currentTimeMillis() + openDurationMillis);
            log.warn("AI 熔断器打开，{} 秒内快速降级（连续失败 {} 次）", openDurationMillis / 1000, failures);
        }
    }

    public String state() {
        return state.name();
    }
}
