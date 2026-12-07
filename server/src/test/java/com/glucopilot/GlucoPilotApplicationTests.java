package com.glucopilot;

import static org.assertj.core.api.Assertions.assertThat;

import com.glucopilot.ai.service.AiChatService;
import com.glucopilot.glucose.dto.GlucoseDtos;
import com.glucopilot.glucose.service.GlucoseAnalyticsService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * 上下文装配集成测试。
 *
 * <p>用内存 H2 启动完整 Spring 上下文，验证：</p>
 * <ul>
 *   <li>全部 Bean 能装配（含 18 张表的 MyBatis 映射、Security、线程池、熔断器）</li>
 *   <li>schema.sql 在 H2 上可执行</li>
 *   <li>指标引擎在无数据时返回 NO_DATA 而不是抛异常</li>
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("h2")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:gp-test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE;DB_CLOSE_DELAY=-1",
        "app.seed.enabled=false",
        "management.health.redis.enabled=false"
})
class GlucoPilotApplicationTests {

    @Autowired
    private GlucoseAnalyticsService analyticsService;

    @Autowired
    private AiChatService aiChatService;

    @Test
    @DisplayName("Spring 上下文可完整启动")
    void contextLoads() {
        assertThat(analyticsService).isNotNull();
        assertThat(aiChatService).isNotNull();
    }

    @Test
    @DisplayName("无数据时指标返回 NO_DATA 而非抛异常")
    void emptySummaryIsSafe() {
        GlucoseDtos.SummaryVO summary = analyticsService.summary(999999L, 7);
        assertThat(summary.count()).isZero();
        assertThat(summary.scoreLevel()).isEqualTo("NO_DATA");
        assertThat(summary.score()).isZero();
    }

    @Test
    @DisplayName("AI 运行时状态可读，熔断器初始为 CLOSED")
    void runtimeStatusAvailable() {
        assertThat(aiChatService.runtimeStatus())
                .containsEntry("circuitState", "CLOSED")
                .containsKey("activeStreams")
                .containsKey("maxConcurrentStreams");
    }

    @Test
    @DisplayName("血糖分级边界符合临床定义")
    void levelBoundaries() {
        assertThat(analyticsService.levelOf(new java.math.BigDecimal("3.8"))).isEqualTo("LOW");
        assertThat(analyticsService.levelOf(new java.math.BigDecimal("3.9"))).isEqualTo("IN_RANGE");
        assertThat(analyticsService.levelOf(new java.math.BigDecimal("10.0"))).isEqualTo("IN_RANGE");
        assertThat(analyticsService.levelOf(new java.math.BigDecimal("10.1"))).isEqualTo("HIGH");
        assertThat(analyticsService.levelOf(new java.math.BigDecimal("13.9"))).isEqualTo("HIGH");
        assertThat(analyticsService.levelOf(new java.math.BigDecimal("14.0"))).isEqualTo("VERY_HIGH");
    }
}
