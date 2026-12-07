package com.glucopilot.ai.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.glucopilot.ai.config.AiProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 并发闸门测试 —— 验证「全局信号量 + 每用户互斥」的两级限流语义。
 */
class StreamGuardTest {

    private AiProperties properties;
    private StreamGuard guard;

    @BeforeEach
    void setUp() {
        properties = new AiProperties();
        properties.setMaxConcurrentStreams(3);
        properties.setMaxConcurrentStreamsPerUser(1);
        guard = new StreamGuard(properties, new SimpleMeterRegistry());
    }

    @Test
    @DisplayName("同一用户第二次开流应被拒绝")
    void sameUserCannotOpenTwoStreams() {
        assertThat(guard.tryAcquire(1L)).isTrue();
        assertThat(guard.tryAcquire(1L)).isFalse();

        guard.release(1L);
        assertThat(guard.tryAcquire(1L)).isTrue();
    }

    @Test
    @DisplayName("不同用户可各占一个并发位")
    void differentUsersGetIndependentPermits() {
        assertThat(guard.tryAcquire(1L)).isTrue();
        assertThat(guard.tryAcquire(2L)).isTrue();
        assertThat(guard.tryAcquire(3L)).isTrue();
        // 全局只有 3 个许可，第 4 个用户应被拒绝
        assertThat(guard.tryAcquire(4L)).isFalse();
    }

    @Test
    @DisplayName("释放后活跃数应归零，不泄漏许可")
    void releaseRestoresPermits() {
        for (long user = 1; user <= 3; user++) {
            assertThat(guard.tryAcquire(user)).isTrue();
        }
        assertThat(guard.activeCount()).isEqualTo(3);

        for (long user = 1; user <= 3; user++) {
            guard.release(user);
        }
        assertThat(guard.activeCount()).isZero();
        assertThat(guard.availablePermits()).isEqualTo(3);
    }

    @Test
    @DisplayName("并发抢许可不会超发")
    void concurrentAcquireNeverExceedsLimit() throws InterruptedException {
        int threads = 20;
        Thread[] workers = new Thread[threads];
        int[] granted = new int[1];

        for (int i = 0; i < threads; i++) {
            long userId = 100L + i;
            workers[i] = new Thread(() -> {
                if (guard.tryAcquire(userId)) {
                    synchronized (granted) {
                        granted[0]++;
                    }
                }
            });
        }
        for (Thread t : workers) {
            t.start();
        }
        for (Thread t : workers) {
            t.join();
        }

        assertThat(granted[0]).isEqualTo(3);
    }
}
