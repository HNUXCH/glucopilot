package com.glucopilot.ai.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AI 对话相关的可调参数。
 *
 * <p>全部外部化到 {@code application.yml} 的 {@code app.ai.*}，便于线上灰度调参。</p>
 */
@Data
@ConfigurationProperties(prefix = "app.ai")
public class AiProperties {

    /** Python AI 服务地址 */
    private String baseUrl = "http://127.0.0.1:8000";


    /** 首字节超时：超过则判定 AI 服务不可用并降级 */
    private Duration connectTimeout = Duration.ofSeconds(3);

    private Duration readTimeout = Duration.ofSeconds(120);

    /** 单次流式回答最长时长 */
    private Duration streamTimeout = Duration.ofSeconds(120);

    /** 全局并发流上限，超过直接 429，保护下游 */
    private int maxConcurrentStreams = 200;

    /** 单个用户允许的并发流（正常人只需 1 条） */
    private int maxConcurrentStreamsPerUser = 1;
    /** 闸门模式：auto / local / redis */
    private String gateMode = "auto";
    /** 单次 SSE 写入超过该毫秒数即判定为慢客户端 */
    private long slowClientThresholdMs = 800;

    /** 单用户每小时对话次数上限 */
    private int hourlyQuota = 60;

    /** 单用户每日对话次数上限 */
    private int dailyQuota = 300;

    /** 上下文窗口：最多回传多少轮历史 */
    private int contextMaxTurns = 12;

    /** 上下文 token 预算（粗估） */
    private int contextTokenBudget = 3000;

    /** 会话累计多少轮后触发上下文压缩 */
    private int summarizeAfterTurns = 8;

    /** AI 不可用时是否启用本地规则降级回答 */
    private boolean fallbackEnabled = true;

    /** 熔断：连续失败多少次后打开 */
    private int circuitFailureThreshold = 5;

    /** 熔断打开后多久进入半开 */
    private Duration circuitOpenDuration = Duration.ofSeconds(30);

    /** 客户端每秒可发起的对话请求（防刷） */
    private int rateLimitPerHour = 60;
}
