package com.glucopilot.ai.support;

import com.glucopilot.ai.config.AiProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import com.glucopilot.ai.support.gate.StreamGate;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * 流式对话的并发闸门（背压保护）。
 *
 * <p>为什么需要：</p>
 * <ol>
 *   <li>每条 SSE 连接都会占用一个后台工作线程与一条到 AI 服务的 HTTP 连接；
 *       如果没有上限，突发流量会同时打爆本机线程池与下游模型服务。</li>
 *   <li>同一用户开多条并发流没有业务意义，反而容易被脚本刷；
 *       因此做「全局信号量 + 每用户互斥」两级限制。</li>
 *   <li>获取失败立刻返回 429，而不是排队 —— 排队会让首字节延迟不可控，
 *       对交互式场景体验更差。</li>
 * </ol>
 *
 * <p>同时暴露 Micrometer 指标，便于 Grafana 观测实时并发与耗时分布。</p>
 */
@Component
public class StreamGuard {

    private final StreamGate gate;

    private final AtomicLong activeStreams = new AtomicLong();
    private final MeterRegistry meterRegistry;
    private final Counter slowClientCounter;

    private final Counter rejectedCounter;
    private final Counter successCounter;
    private final Counter failureCounter;
    private final Counter fallbackCounter;
    private final Timer ttftTimer;
    private final Timer durationTimer;

    public StreamGuard(AiProperties properties, MeterRegistry meterRegistry, StreamGate gate) {
        this.gate = gate;
        this.meterRegistry = meterRegistry;
        this.slowClientCounter = Counter.builder("ai.stream.slow_client")
                .description("写入阻塞超时被判定为慢客户端的次数")
                .register(meterRegistry);

        this.rejectedCounter = Counter.builder("ai.stream.rejected")
                .description("因并发/配额被拒绝的流式请求数").register(meterRegistry);
        this.successCounter = Counter.builder("ai.stream.success").register(meterRegistry);
        this.failureCounter = Counter.builder("ai.stream.failure").register(meterRegistry);
        this.fallbackCounter = Counter.builder("ai.stream.fallback").register(meterRegistry);
        this.ttftTimer = Timer.builder("ai.stream.ttft").publishPercentiles(0.5, 0.95, 0.99)
                .description("首 Token 延迟").register(meterRegistry);
        this.durationTimer = Timer.builder("ai.stream.duration").publishPercentiles(0.5, 0.95, 0.99)
                .register(meterRegistry);

        Gauge.builder("ai.stream.active", activeStreams, AtomicLong::get)
                .description("当前活跃的 SSE 流数量")
                .register(meterRegistry);
        Gauge.builder("ai.stream.gate.distributed", gate, g -> g.distributed() ? 1 : 0)
                .description("闸门是否跨实例共享配额（1=分布式）")
                .register(meterRegistry);
    }

    /**
     * 尝试获取一个流式许可。
     *
     * @return true 表示获取成功，调用方必须在 finally 中 {@link #release(Long)}
     */
    public boolean tryAcquire(Long patientId) {
        if (!gate.tryAcquire(patientId)) {
            rejectedCounter.increment();
            return false;
        }
        activeStreams.incrementAndGet();
        return true;
    }

    public void release(Long patientId) {
        gate.release(patientId);
        activeStreams.decrementAndGet();
    }

    /** 闸门实现模式（local / redis），启动日志与巡检用。 */
    public String gateMode() {
        return gate.mode();
    }

    /** 记录一次慢客户端（写入阻塞超时）。 */
    public void recordSlowClient() {
        slowClientCounter.increment();
    }

    public long activeCount() {
        return activeStreams.get();
    }



    public void recordSuccess() {
        successCounter.increment();
    }

    public void recordFailure() {
        failureCounter.increment();
    }

    public void recordFallback() {
        fallbackCounter.increment();
    }

    public void recordTtft(long millis) {
        ttftTimer.record(java.time.Duration.ofMillis(Math.max(millis, 0)));
    }

    public void recordDuration(long millis) {
        durationTimer.record(java.time.Duration.ofMillis(Math.max(millis, 0)));
    }

    public MeterRegistry meterRegistry() {
        return meterRegistry;
    }
}
