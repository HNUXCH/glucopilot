package com.glucopilot.auth.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 登录失败锁定。
 *
 * <p>防暴力破解：同一用户名连续失败 N 次后锁定 M 分钟。
 * 用本地 Caffeine 实现，单机有效；集群部署时改用 Redis 计数并共享状态。</p>
 */
@Service
public class LoginAttemptService {

    private final int maxAttempts;
    private final Duration lockDuration;
    private final Cache<String, AtomicInteger> failures;
    private final Cache<String, Long> lockedUntil;

    public LoginAttemptService(@Value("${app.security.max-login-attempts:5}") int maxAttempts,
                               @Value("${app.security.lock-minutes:15}") int lockMinutes) {
        this.maxAttempts = maxAttempts;
        this.lockDuration = Duration.ofMinutes(lockMinutes);
        this.failures = Caffeine.newBuilder().expireAfterWrite(lockDuration).maximumSize(10_000).build();
        this.lockedUntil = Caffeine.newBuilder().expireAfterWrite(lockDuration).maximumSize(10_000).build();
    }

    public boolean isLocked(String username) {
        Long until = lockedUntil.getIfPresent(username);
        if (until == null) {
            return false;
        }
        if (System.currentTimeMillis() >= until) {
            lockedUntil.invalidate(username);
            failures.invalidate(username);
            return false;
        }
        return true;
    }

    public void onFailure(String username) {
        AtomicInteger counter = failures.get(username, k -> new AtomicInteger(0));
        int count = counter == null ? 1 : counter.incrementAndGet();
        if (count >= maxAttempts) {
            lockedUntil.put(username, System.currentTimeMillis() + lockDuration.toMillis());
        }
    }

    public void onSuccess(String username) {
        failures.invalidate(username);
        lockedUntil.invalidate(username);
    }

    public int remainingAttempts(String username) {
        AtomicInteger counter = failures.getIfPresent(username);
        return counter == null ? maxAttempts : Math.max(0, maxAttempts - counter.get());
    }
}
