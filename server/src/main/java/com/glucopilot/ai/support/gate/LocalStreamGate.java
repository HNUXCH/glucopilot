package com.glucopilot.ai.support.gate;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 单机闸门：JVM 信号量 + 每用户计数。
 *
 * <p>多实例部署时每个实例各持一份配额，实际总并发 = 实例数 × 上限，
 * 所以只在没有 Redis 时使用。</p>
 */
public class LocalStreamGate implements StreamGate {

    private final Semaphore globalPermits;
    private final int perUserLimit;
    private final Map<Long, Integer> userHolds = new ConcurrentHashMap<>();
    private final AtomicLong activeStreams = new AtomicLong();

    public LocalStreamGate(int maxConcurrent, int perUserLimit) {
        this.globalPermits = new Semaphore(maxConcurrent, true);
        this.perUserLimit = Math.max(perUserLimit, 1);
    }

    @Override
    public boolean tryAcquire(Long patientId) {
        Integer current = userHolds.merge(patientId, 1, Integer::sum);
        if (current > perUserLimit) {
            userHolds.merge(patientId, -1, Integer::sum);
            return false;
        }
        if (!globalPermits.tryAcquire()) {
            userHolds.merge(patientId, -1, Integer::sum);
            return false;
        }
        activeStreams.incrementAndGet();
        return true;
    }

    @Override
    public void release(Long patientId) {
        userHolds.computeIfPresent(patientId, (k, v) -> v <= 1 ? null : v - 1);
        globalPermits.release();
        activeStreams.decrementAndGet();
    }

    @Override
    public long activeCount() {
        return activeStreams.get();
    }

    @Override
    public String mode() {
        return "local";
    }
}
