package com.glucopilot.ai.support.gate;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("本机闸门")
class LocalStreamGateTest {

    @Test
    @DisplayName("同一用户超过每用户上限即拒绝")
    void rejectsSecondStreamOfSameUser() {
        LocalStreamGate gate = new LocalStreamGate(10, 1);
        assertThat(gate.tryAcquire(1L)).isTrue();
        assertThat(gate.tryAcquire(1L)).isFalse();
        gate.release(1L);
        assertThat(gate.tryAcquire(1L)).isTrue();
    }

    @Test
    @DisplayName("全局配额用尽后其他用户也被拒绝")
    void rejectsWhenGlobalFull() {
        LocalStreamGate gate = new LocalStreamGate(2, 5);
        assertThat(gate.tryAcquire(1L)).isTrue();
        assertThat(gate.tryAcquire(2L)).isTrue();
        assertThat(gate.tryAcquire(3L)).isFalse();

        gate.release(1L);
        assertThat(gate.tryAcquire(3L)).isTrue();
        assertThat(gate.activeCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("并发抢配额不会超发")
    void neverOverGrantsUnderConcurrency() throws Exception {
        int permit = 5;
        int threads = 40;
        LocalStreamGate gate = new LocalStreamGate(permit, permUserHoldsAll());

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger granted = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            long userId = i + 1L;
            pool.submit(() -> {
                try {
                    start.await();
                    if (gate.tryAcquire(userId)) {
                        granted.incrementAndGet();
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();

        assertThat(granted.get()).isEqualTo(permit);
    }

    /** 每用户上限给足，确保测的是全局配额 */
    private int permUserHoldsAll() {
        return 100;
    }
}
