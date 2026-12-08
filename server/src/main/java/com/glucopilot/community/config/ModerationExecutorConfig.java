package com.glucopilot.community.config;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 内容审核线程池。
 *
 * <p><b>为什么要独立线程池：</b>审核可能调用模型服务（最长数秒），
 * 如果放在发帖请求线程里同步执行，用户要等审核完才能拿到「发布成功」。
 * 拆出来之后发帖接口只做一次 INSERT + 投递事件，耗时降到毫秒级。</p>
 *
 * <p><b>为什么用 AbortPolicy 而不是 CallerRuns：</b>CallerRuns 会把任务顶回调用线程，
 * 等于悄悄退化成同步；这里宁可让任务被拒绝 —— 帖子仍是 PENDING，
 * 由 {@code ModerationSweeper} 兜底重试，既保住响应速度也不会丢内容。</p>
 */
@Configuration
public class ModerationExecutorConfig {

    @Bean(name = "moderationExecutor", destroyMethod = "shutdown")
    public ThreadPoolExecutor moderationExecutor() {
        AtomicInteger seq = new AtomicInteger();
        return new ThreadPoolExecutor(
                2, 4,
                60, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(200),
                r -> {
                    Thread t = new Thread(r, "moderation-" + seq.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }
}
