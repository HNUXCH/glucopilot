package com.glucopilot.ai.support.gate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("带降级的闸门")
class ResilientStreamGateTest {

    private SimpleMeterRegistry meterRegistry;
    private StreamGate primary;
    private LocalStreamGate fallback;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        primary = mock(StreamGate.class);
        when(primary.mode()).thenReturn("redis");
        when(primary.distributed()).thenReturn(true);
        fallback = new LocalStreamGate(2, 1);
    }

    @Test
    @DisplayName("Redis 正常时直接透传结果")
    void delegatesWhenHealthy() {
        when(primary.tryAcquire(anyLong())).thenReturn(true);
        ResilientStreamGate gate = new ResilientStreamGate(primary, fallback, meterRegistry);

        assertThat(gate.tryAcquire(1L)).isTrue();
        assertThat(gate.isDegraded()).isFalse();
        assertThat(gate.mode()).isEqualTo("redis");
    }

    @Test
    @DisplayName("Redis 抛异常时降级到本机限流，而不是拒绝服务")
    void fallsBackToLocalOnFailure() {
        when(primary.tryAcquire(anyLong())).thenThrow(new RuntimeException("connection refused"));
        ResilientStreamGate gate = new ResilientStreamGate(primary, fallback, meterRegistry);

        assertThat(gate.tryAcquire(1L)).isTrue();  // 本机放行
        assertThat(gate.isDegraded()).isTrue();
        assertThat(meterRegistry.counter("ai.stream.gate.degrade").count()).isEqualTo(1.0);

        // 降级期间同一用户的第二个流仍被本机每用户上限拦住
        assertThat(gate.tryAcquire(1L)).isFalse();
    }

    @Test
    @DisplayName("Redis 恢复后标记复位")
    void recoversAfterFailure() {
        when(primary.tryAcquire(anyLong())).thenThrow(new RuntimeException("boom")).thenReturn(true);
        ResilientStreamGate gate = new ResilientStreamGate(primary, fallback, meterRegistry);

        gate.tryAcquire(2L);
        assertThat(gate.isDegraded()).isTrue();

        gate.tryAcquire(2L);
        assertThat(gate.isDegraded()).isFalse();
    }

    @Test
    @DisplayName("release 失败也降级，避免许可泄漏")
    void releaseFallsBackToo() {
        doThrowOnRelease();
        ResilientStreamGate gate = new ResilientStreamGate(primary, fallback, meterRegistry);
        gate.release(3L);
        assertThat(gate.isDegraded()).isTrue();
    }

    private void doThrowOnRelease() {
        org.mockito.Mockito.doThrow(new RuntimeException("redis down")).when(primary).release(anyLong());
    }
}
