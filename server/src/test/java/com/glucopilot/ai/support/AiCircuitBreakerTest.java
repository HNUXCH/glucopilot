package com.glucopilot.ai.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.glucopilot.ai.config.AiProperties;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 熔断器状态机测试。
 */
class AiCircuitBreakerTest {

    private AiCircuitBreaker breaker;

    @BeforeEach
    void setUp() {
        AiProperties properties = new AiProperties();
        properties.setCircuitFailureThreshold(3);
        properties.setCircuitOpenDuration(Duration.ofMillis(150));
        breaker = new AiCircuitBreaker(properties);
    }

    @Test
    @DisplayName("初始为 CLOSED，允许请求")
    void closedByDefault() {
        assertThat(breaker.state()).isEqualTo("CLOSED");
        assertThat(breaker.allowRequest()).isTrue();
    }

    @Test
    @DisplayName("连续失败达到阈值后打开熔断")
    void opensAfterThreshold() {
        breaker.onFailure();
        breaker.onFailure();
        assertThat(breaker.state()).isEqualTo("CLOSED");

        breaker.onFailure();
        assertThat(breaker.state()).isEqualTo("OPEN");
        assertThat(breaker.allowRequest()).isFalse();
    }

    @Test
    @DisplayName("打开时长过后进入半开，放行探测请求")
    void halfOpenAfterCooldown() throws InterruptedException {
        for (int i = 0; i < 3; i++) {
            breaker.onFailure();
        }
        assertThat(breaker.allowRequest()).isFalse();

        Thread.sleep(200);
        assertThat(breaker.allowRequest()).isTrue();
        assertThat(breaker.state()).isEqualTo("HALF_OPEN");
    }

    @Test
    @DisplayName("半开状态下探测成功则恢复 CLOSED")
    void recoversOnSuccess() throws InterruptedException {
        for (int i = 0; i < 3; i++) {
            breaker.onFailure();
        }
        Thread.sleep(200);
        breaker.allowRequest();

        breaker.onSuccess();
        assertThat(breaker.state()).isEqualTo("CLOSED");
        assertThat(breaker.allowRequest()).isTrue();
    }
}
