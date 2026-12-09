package com.glucopilot.ai.support.gate;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 带降级的闸门：优先走分布式实现，出问题时退到本机实现。
 *
 * <p>降级方向的选择很重要——闸门是「保护下游」的，但如果 Redis 抖动就拒绝所有请求，
 * 就变成了「保护下游导致业务不可用」。所以这里 <b>失败即降级到本机限流</b>，
 * 宁可单机配额不精确，也不让用户打不开对话。</p>
 */
public class ResilientStreamGate implements StreamGate {

    private static final Logger log = LoggerFactory.getLogger(ResilientStreamGate.class);

    private final StreamGate primary;
    private final StreamGate fallback;
    private final Counter degradeCounter;

    /** 当前是否处于降级状态（用于日志去重，避免每请求刷屏） */
    private volatile boolean degraded = false;

    public ResilientStreamGate(StreamGate primary, StreamGate fallback, MeterRegistry meterRegistry) {
        this.primary = primary;
        this.fallback = fallback;
        this.degradeCounter = Counter.builder("ai.stream.gate.degrade")
                .description("分布式闸门降级到本机的次数")
                .register(meterRegistry);
    }

    @Override
    public boolean tryAcquire(Long patientId) {
        try {
            boolean granted = primary.tryAcquire(patientId);
            if (degraded) {
                degraded = false;
                log.info("分布式闸门已恢复，mode={}", primary.mode());
            }
            return granted;
        } catch (Exception ex) {
            markDegraded(ex);
            return fallback.tryAcquire(patientId);
        }
    }

    @Override
    public void release(Long patientId) {
        try {
            primary.release(patientId);
        } catch (Exception ex) {
            markDegraded(ex);
            fallback.release(patientId);
        }
    }

    @Override
    public long activeCount() {
        return fallback.activeCount();
    }

    @Override
    public String mode() {
        return primary.mode();
    }

    @Override
    public boolean distributed() {
        return primary.distributed();
    }

    public boolean isDegraded() {
        return degraded;
    }

    private void markDegraded(Exception ex) {
        degradeCounter.increment();
        if (!degraded) {
            degraded = true;
            log.warn("分布式闸门不可用，本次降级到本机限流: {}", ex.getMessage());
        }
    }
}
