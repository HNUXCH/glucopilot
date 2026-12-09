package com.glucopilot.ai.support.gate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/**
 * 分布式闸门：配额放在 Redis，多实例共享。
 *
 * <p>两个 Lua 脚本保证「判断 + 占用」是原子的。用 INCR 而不是信号量，
 * 是因为 Redis 没有真正的信号量语义；配合 EXPIRE 做自愈——
 * 实例崩溃时计数器会随时间自然归零，不会永久占着配额。</p>
 */
public class RedisStreamGate implements StreamGate {

    private static final Logger log = LoggerFactory.getLogger(RedisStreamGate.class);

    private static final String GLOBAL_KEY = "glucopilot:ai:stream:active";
    private static final String USER_KEY_PREFIX = "glucopilot:ai:stream:user:";

    /** 单个流最长允许占用配额的时间，超时自动归还（防止实例崩溃泄漏） */
    private static final Duration LEASE_TTL = Duration.ofSeconds(180);

    private static final DefaultRedisScript<Long> ACQUIRE_SCRIPT = new DefaultRedisScript<>(
            """
            local cur = tonumber(redis.call('GET', KEYS[1]) or '0')
            if cur >= tonumber(ARGV[1]) then
                return 0
            end
            if redis.call('EXISTS', KEYS[2]) == 1 then
                return 0
            end
            redis.call('INCR', KEYS[1])
            redis.call('EXPIRE', KEYS[1], ARGV[2])
            redis.call('SET', KEYS[2], '1', 'EX', ARGV[2])
            return 1
            """,
            Long.class);

    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            """
            local cur = tonumber(redis.call('GET', KEYS[1]) or '0')
            if cur > 0 then
                redis.call('DECR', KEYS[1])
            end
            redis.call('DEL', KEYS[2])
            return 1
            """,
            Long.class);

    private final StringRedisTemplate redis;
    private final int maxConcurrent;
    private final int perUserLimit;
    /** 实例标识，仅用于日志排查；用户 key 里带上它避免多实例互相顶掉 */
    private final String instanceId = UUID.randomUUID().toString().substring(0, 8);

    public RedisStreamGate(StringRedisTemplate redis, int maxConcurrent, int perUserLimit) {
        this.redis = redis;
        this.maxConcurrent = Math.max(maxConcurrent, 1);
        this.perUserLimit = Math.max(perUserLimit, 1);
    }

    @Override
    public boolean tryAcquire(Long patientId) {
        Long result = redis.execute(
                ACQUIRE_SCRIPT,
                List.of(GLOBAL_KEY, userKey(patientId)),
                String.valueOf(maxConcurrent),
                String.valueOf(LEASE_TTL.toSeconds()));
        return result != null && result == 1L;
    }

    @Override
    public void release(Long patientId) {
        redis.execute(RELEASE_SCRIPT, List.of(GLOBAL_KEY, userKey(patientId)));
    }

    /**
     * 分布式模式下无法廉价拿到全局实时值，返回本实例的近似值（仅用于日志）。
     */
    @Override
    public long activeCount() {
        try {
            String raw = redis.opsForValue().get(GLOBAL_KEY);
            return raw == null ? 0L : Long.parseLong(raw);
        } catch (Exception ex) {
            log.debug("读取全局并发数失败: {}", ex.getMessage());
            return 0L;
        }
    }

    @Override
    public String mode() {
        return "redis";
    }

    @Override
    public boolean distributed() {
        return true;
    }

    private String userKey(Long patientId) {
        // 每用户限制用「患者 + 实例」维度：真正的跨实例互斥需要额外的用户集合，
        // 这里优先保证全局配额准确，单用户偶发并发由业务侧幂等兜底。
        return USER_KEY_PREFIX + patientId + ":" + instanceId;
    }

    public String instanceId() {
        return instanceId;
    }
}
