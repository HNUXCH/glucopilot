package com.glucopilot.common.util;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/**
 * 轻量级固定窗口限流器（单机）。
 *
 * <p>用于 AI 对话、验证码、发帖等易被滥用的接口。
 * 集群部署时替换为 Redis + Lua 的滑动窗口实现即可（接口保持一致）。</p>
 */
@Component
public class SimpleRateLimiter {

    private record Window(long epochSecond, AtomicInteger counter) {
    }

    private final Cache<String, Window> cache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(10))
            .maximumSize(100_000)
            .build();

    /**
     * 尝试获取一个配额。
     *
     * @param key          限流维度，例如 {@code ai:chat:1}
     * @param limit        窗口内允许次数
     * @param windowSecond 窗口长度（秒）
     * @return true 表示放行
     */
    public boolean tryAcquire(String key, int limit, int windowSecond) {
        long epochSecond = System.currentTimeMillis() / 1000 / windowSecond;
        Window window = cache.get(key, k -> new Window(epochSecond, new AtomicInteger(0)));
        if (window.epochSecond() != epochSecond) {
            window = new Window(epochSecond, new AtomicInteger(0));
            cache.put(key, window);
        }
        return window.counter().incrementAndGet() <= limit;
    }
}
