package com.glucopilot.ai.support.gate;

/**
 * 流式对话的并发闸门。
 *
 * <p>抽象的原因：单机部署用 JVM 信号量就够，多实例部署必须换成 Redis，
 * 否则每个实例各限各的，实际并发是「实例数 × 上限」——这正是原来
 * {@code StreamGuard} 最明显的天花板。</p>
 */
public interface StreamGate {

    /**
     * 尝试获取一个流式许可。
     *
     * @param patientId 患者 ID，用于「同一用户并发开流」的限制
     * @return true 表示获取成功，调用方必须在 finally 中 {@link #release(Long)}
     */
    boolean tryAcquire(Long patientId);

    /** 释放许可（必须与成功的 tryAcquire 一一对应）。 */
    void release(Long patientId);

    /** 当前活跃流数量（本实例视角；分布式模式下是本实例自己持有的）。 */
    long activeCount();

    /** 实现标识：local / redis。 */
    String mode();

    /** 是否跨实例共享配额。 */
    default boolean distributed() {
        return false;
    }
}
