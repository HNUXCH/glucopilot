package com.glucopilot.ai.support.gate;

import com.glucopilot.ai.config.AiProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 闸门装配：按 {@code app.ai.gate.mode} 选择实现。
 *
 * <ul>
 *   <li>{@code local}：只在本机限流（单实例部署）</li>
 *   <li>{@code redis}：强制分布式，连不上直接启动失败（生产推荐，问题早暴露）</li>
 *   <li>{@code auto}（默认）：能连上 Redis 就用分布式，连不上退到本机并打日志</li>
 * </ul>
 */
@Configuration
public class StreamGateConfig {

    private static final Logger log = LoggerFactory.getLogger(StreamGateConfig.class);

    @Bean
    public StreamGate streamGate(AiProperties properties,
                                 MeterRegistry meterRegistry,
                                 StringRedisTemplate redisTemplate) {
        int max = properties.getMaxConcurrentStreams();
        int perUser = properties.getMaxConcurrentStreamsPerUser();
        String mode = properties.getGateMode() == null ? "auto" : properties.getGateMode().toLowerCase();

        LocalStreamGate local = new LocalStreamGate(max, perUser);

        if ("local".equals(mode)) {
            log.info("流式闸门使用本机模式（配额 {}），多实例部署时请切换到 redis", max);
            return local;
        }

        boolean reachable = ping(redisTemplate);
        if (!reachable) {
            if ("redis".equals(mode)) {
                throw new IllegalStateException("app.ai.gate.mode=redis 但 Redis 不可达，请检查连接配置");
            }
            log.warn("Redis 不可达，流式闸门退到本机模式（配额 {}）；多实例部署会失去全局配额", max);
            return local;
        }

        log.info("流式闸门使用 Redis 分布式模式（全局配额 {}，租约 {}s）",
                max, 180);
        return new ResilientStreamGate(new RedisStreamGate(redisTemplate, max, perUser), local, meterRegistry);
    }

    private boolean ping(StringRedisTemplate redisTemplate) {
        try {
            String pong = redisTemplate.getConnectionFactory() == null
                    ? null
                    : redisTemplate.getConnectionFactory().getConnection().ping();
            return pong != null;
        } catch (Exception ex) {
            log.debug("Redis ping 失败: {}", ex.getMessage());
            return false;
        }
    }
}
