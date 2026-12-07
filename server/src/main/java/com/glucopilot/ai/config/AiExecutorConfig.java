package com.glucopilot.ai.config;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * AI 模块线程模型。
 *
 * <p><b>为什么要独立线程池：</b>SSE 是长连接，一条流会占用一个线程直到回答结束（通常 3~30 秒）。
 * 如果直接用 Tomcat 的请求线程，200 并发就会把 Web 容器打满，导致普通接口也排队。
 * 因此 Controller 只负责创建 {@code SseEmitter} 并立即返回（Tomcat 线程立刻释放），
 * 真正的读流、转发、落库全部丢到 {@code aiStreamExecutor}。</p>
 *
 * <p><b>为什么队列要小：</b>大队列会让任务长时间排队，首字节延迟不可控。
 * 这里采用「小队列 + 快速扩容到 max」策略，配合 {@link com.glucopilot.ai.support.StreamGuard}
 * 的信号量做前置限流，队列满时直接拒绝而不是无限堆积。</p>
 */
@Configuration
@EnableConfigurationProperties(AiProperties.class)
public class AiExecutorConfig {

    @Bean(name = "aiStreamExecutor", destroyMethod = "shutdown")
    public ThreadPoolExecutor aiStreamExecutor() {
        AtomicInteger seq = new AtomicInteger();
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                32, 256,
                60, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(32),
                r -> {
                    Thread t = new Thread(r, "ai-stream-" + seq.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    /**
     * 落库专用线程池：把 AI 消息写库、会话计数更新等 IO 从流线程剥离。
     * 队列较长 + CallerRunsPolicy，保证极端情况下不丢审计数据。
     */
    @Bean(name = "aiPersistExecutor", destroyMethod = "shutdown")
    public ThreadPoolExecutor aiPersistExecutor() {
        AtomicInteger seq = new AtomicInteger();
        return new ThreadPoolExecutor(
                4, 16,
                60, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(2000),
                r -> {
                    Thread t = new Thread(r, "ai-persist-" + seq.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.CallerRunsPolicy());
    }

    /**
     * 共享 HttpClient：内部维护连接池，复用到 AI 服务的长连接，避免每次握手。
     * 注意：JDK 17 的 HttpClient 没有 close()，需 JDK 21+ 才支持销毁钩子。
     */
    @Bean
    public HttpClient aiHttpClient(AiProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(properties.getConnectTimeout())
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .executor(java.util.concurrent.Executors.newFixedThreadPool(32, r -> {
                    Thread t = new Thread(r, "ai-http");
                    t.setDaemon(true);
                    return t;
                }))
                .build();
    }

    @Bean
    public Duration aiStreamTimeout(AiProperties properties) {
        return properties.getStreamTimeout();
    }
}
