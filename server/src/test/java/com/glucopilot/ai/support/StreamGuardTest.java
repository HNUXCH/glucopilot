package com.glucopilot.ai.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.glucopilot.ai.config.AiProperties;
import com.glucopilot.ai.support.gate.LocalStreamGate;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 并发闸门测试 —— 验证「限流委托 + 指标打点」。
 *
 * <p>许可语义本身在 {@link com.glucopilot.ai.support.gate.LocalStreamGateTest} 里验证，
 * 这里只关心 StreamGuard 是否正确委托并把拒绝数记进指标。</p>
 */
class StreamGuardTest {

    private AiProperties properties;
    private SimpleMeterRegistry meterRegistry;
    private StreamGuard guard;

    @BeforeEach
    void setUp() {
        properties = new AiProperties();
        properties.setMaxConcurrentStreams(3);
        properties.setMaxConcurrentStreamsPerUser(1);
        meterRegistry = new SimpleMeterRegistry();
        guard = new StreamGuard(properties, meterRegistry, new LocalStreamGate(3, 1));
    }

    @Test
    @DisplayName("获取成功时活跃数 +1，释放后归零")
    void tracksActiveCount() {
        assertThat(guard.tryAcquire(1L)).isTrue();
        assertThat(guard.activeCount()).isEqualTo(1);

        guard.release(1L);
        assertThat(guard.activeCount()).isZero();
    }

    @Test
    @DisplayName("被拒绝时计入 ai.stream.rejected 指标")
    void countsRejections() {
        assertThat(guard.tryAcquire(1L)).isTrue();
        assertThat(guard.tryAcquire(1L)).isFalse();

        assertThat(meterRegistry.counter("ai.stream.rejected").count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("闸门模式透出为 local")
    void exposesGateMode() {
        assertThat(guard.gateMode()).isEqualTo("local");
        assertThat(meterRegistry.get("ai.stream.gate.distributed").gauge().value()).isZero();
    }

    @Test
    @DisplayName("慢客户端计数可累加")
    void recordsSlowClient() {
        guard.recordSlowClient();
        guard.recordSlowClient();
        assertThat(meterRegistry.counter("ai.stream.slow_client").count()).isEqualTo(2.0);
    }
}
