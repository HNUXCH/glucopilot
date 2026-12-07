package com.glucopilot.community.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * 两段式内容安全审核器：<b>本地规则 + OpenAI 兼容大模型</b>。
 *
 * <h3>为什么是两段式</h3>
 * <ol>
 *   <li><b>规则层（零延迟、零成本）</b>：正则命中医疗广告导流、绝对化疗效、手机号、
 *       辱骂、违法关键词。社区里 80% 的垃圾帖是「加微信」「包治糖尿病」这类模板文案，
 *       用几十条正则就能拦掉，不必为每一条帖子付一次模型调用。</li>
 *   <li><b>模型层（可选、慢、贵）</b>：规则看不懂「阴阳怪气」的软广和变体写法，
 *       由大模型给出 0~1 的风险分。开关是 {@code app.ai.moderation.enabled}，
 *       网关地址取环境变量 {@code MODERATION_API_BASE}，为空就跳过模型层，
 *       保证本地开发无外网依赖也能跑通整个发帖链路。</li>
 * </ol>
 *
 * <h3>判定策略</h3>
 * <pre>
 *   score &gt;= 0.80  ->  PUBLISHED （直接发布）
 *   0.40 ~ 0.80     ->  PENDING   （转人工，运营端审核）
 *   score &lt;  0.40  ->  REJECTED  （拒绝，理由回显给用户）
 * </pre>
 * 安全分越高说明内容越安全。两层都有结论时<b>取更严格的一方（分数更低者）</b>：
 * 模型只能「加重」判定，不能豁免本地规则已经命中的风险 —— 医疗内容场景下，
 * 宁可多一次人工，也不赌模型不会幻觉放行医疗广告。
 *
 * <h3>可用性</h3>
 * 模型调用超时 3s，任何异常（含超时、4xx/5xx、JSON 解析失败）都自动降级为规则层结论，
 * 外部依赖永远不能阻塞发帖主链路。
 */
@Slf4j
@Service
public class ContentModerationService {

    /** 审核通过阈值：安全分 ≥ 0.8 直接发布。 */
    private static final double PUBLISH_THRESHOLD = 0.8;
    /** 人工复核阈值：安全分 < 0.4 直接拒绝，介于两者之间转人工。 */
    private static final double REJECT_THRESHOLD = 0.4;
    /** 规则层无命中时给出的基础安全分（仍低于 1.0，给模型层留出加重空间）。 */
    private static final double CLEAN_SCORE = 0.95;
    /** 模型调用超时，必须短：审核卡住等于发帖卡住。 */
    private static final int MODEL_TIMEOUT_MS = 3000;
    /** 送给模型的正文上限，避免超长文本撑爆 token 预算。 */
    private static final int MODEL_INPUT_LIMIT = 2000;

    public static final String ACTION_PUBLISHED = "PUBLISHED";
    public static final String ACTION_PENDING = "PENDING";
    public static final String ACTION_REJECTED = "REJECTED";

    /** 判定来源，用于日志排查（落库时统一记为 AI / MANUAL）。 */
    public static final String SOURCE_RULE = "RULE";
    public static final String SOURCE_MODEL = "MODEL";

    private static final String SYSTEM_PROMPT = """
            你是糖尿病社区的内容安全审核器。请判断用户发帖是否存在以下风险：
            1) 医疗广告或私域导流（引导加微信、扫码、留手机号）；
            2) 虚假/绝对化疗效承诺（包治、根治、神药、祖传秘方）；
            3) 辱骂、人身攻击；
            4) 违法违规（毒品、赌博、假药、代开处方等）。
            只输出一个 JSON 对象，不要输出任何解释或 Markdown：
            {"risk":0到1之间的小数,"reason":"不超过60字的中文理由","action":"APPROVE|PENDING|REJECT"}
            risk 越大表示风险越高：0 表示完全安全，1 表示明确违规。
            """;

    /** 规则层：命中即给出对应安全分，分数再由阈值统一映射成状态。 */
    private static final List<Rule> RULES = List.of(
            // ---------- 一级红线：医疗广告 / 导流，直接拒绝 ----------
            rule("医疗广告导流",
                    "加微信|加vx|加v|扫码领|扫码加|扫码进群|免费领取|零元领|私聊领取|私信领取|代理招募|招代理",
                    0.05,
                    "疑似医疗广告或私域导流，禁止在社区留联系方式、引导扫码"),
            rule("绝对化疗效",
                    "包治|根治|治愈糖尿病|降糖神药|神药|祖传秘方|特效药|药到病除|永不复发|彻底治愈|无效退款",
                    0.08,
                    "含绝对化疗效承诺，医疗健康内容不得宣称「根治」「包治」"),
            rule("手机号",
                    "(?<!\\d)1[3-9]\\d{9}(?!\\d)",
                    0.03,
                    "正文包含手机号，存在私下交易或诈骗风险"),
            rule("辱骂攻击",
                    "傻逼|傻b|智障|脑残|去死|贱人|神经病",
                    0.10,
                    "含人身攻击或辱骂词汇"),
            rule("违法违规",
                    "毒品|冰毒|大麻|赌博|枪支|代开处方|假药|办证|刷单|洗钱",
                    0.05,
                    "含违法违规内容"),

            // ---------- 二级关注：不直接拒绝，转人工复核 ----------
            rule("站外链接",
                    "https?://|www\\.",
                    0.50,
                    "包含站外链接，需人工确认是否为广告或诈骗"),
            rule("联系方式暗示",
                    "微信号|vx号|扣扣|qq群|二维码|加群|电话咨询",
                    0.55,
                    "疑似留下联系方式，需人工复核"));

    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String model;
    /** 为空表示「只有规则层」：未开启开关或未配置网关地址。 */
    private final RestClient restClient;

    public ContentModerationService(
            ObjectMapper objectMapper,
            @Value("${app.ai.moderation.enabled:false}") boolean enabled,
            @Value("${MODERATION_API_BASE:}") String apiBase,
            @Value("${MODERATION_API_KEY:}") String apiKey,
            @Value("${MODERATION_MODEL:gpt-4o-mini}") String model) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.model = StringUtils.hasText(model) ? model.trim() : "gpt-4o-mini";
        this.restClient = buildRestClient(enabled, apiBase);
    }

    /**
     * 对一条帖子做内容审核。
     *
     * <p>该方法不会抛异常：审核是「尽力而为」的旁路能力，任何内部失败都降级为规则层结论，
     * 由调用方按 {@link ModerationResult#action()} 决定帖子状态。</p>
     *
     * @param title   标题，可为 null
     * @param content 正文，可为 null
     * @return 统一的审核结论（分数、状态、理由、来源）
     */
    public ModerationResult moderate(String title, String content) {
        String text = ((title == null ? "" : title) + "\n" + (content == null ? "" : content)).trim();
        ModerationResult ruleResult = applyRules(text);

        if (restClient == null) {
            return ruleResult;
        }
        // 规则层已经判了红线，再花一次模型调用没有收益，也避免模型幻觉把广告放行
        if (ACTION_REJECTED.equals(ruleResult.action())) {
            log.debug("本地规则直接拒绝，跳过模型层: reason={}", ruleResult.reason());
            return ruleResult;
        }

        ModerationResult modelResult = callModel(text);
        if (modelResult == null) {
            // 超时 / 报错 / 解析失败：降级为规则层，保证发帖可用性
            log.warn("内容审核模型调用失败，降级为本地规则结果: score={}, action={}",
                    ruleResult.score(), ruleResult.action());
            return ruleResult;
        }
        if (modelResult.score() <= ruleResult.score()) {
            String reason = ACTION_PUBLISHED.equals(ruleResult.action())
                    ? modelResult.reason()
                    : ruleResult.reason() + "；" + modelResult.reason();
            return new ModerationResult(modelResult.score(), modelResult.action(), reason, SOURCE_MODEL);
        }
        return ruleResult;
    }

    /**
     * 只跑本地规则，判断文本是否触碰硬红线。
     *
     * <p>评论、昵称等「轻量内容」不需要走模型（成本高、延迟敏感），
     * 但医疗广告和辱骂必须挡住，因此复用同一套规则。</p>
     */
    public boolean hasBlockingViolation(String text) {
        if (!StringUtils.hasText(text)) {
            return false;
        }
        return applyRules(text).score() < REJECT_THRESHOLD;
    }

    /**
     * 本地规则层：遍历所有规则，取「最严重」（分数最低）的一条作为结论。
     *
     * <p>全量遍历而不是命中即返回，是为了让 auditReason 指向最严重的问题，
     * 用户修改时才知道先改哪儿。规则总量只有几条，遍历开销可以忽略。</p>
     */
    private ModerationResult applyRules(String text) {
        double worstScore = Double.MAX_VALUE;
        String worstReason = null;
        for (Rule rule : RULES) {
            Matcher matcher = rule.pattern().matcher(text);
            if (matcher.find() && rule.score() < worstScore) {
                worstScore = rule.score();
                worstReason = "命中本地规则【" + rule.name() + "】：" + rule.reason()
                        + "（命中片段：" + abbreviate(matcher.group(), 20) + "）";
            }
        }
        if (worstReason == null) {
            return new ModerationResult(CLEAN_SCORE, ACTION_PUBLISHED, null, SOURCE_RULE);
        }
        return new ModerationResult(worstScore, actionOf(worstScore), worstReason, SOURCE_RULE);
    }

    /**
     * 模型层：调用 OpenAI 兼容的 {@code /chat/completions}。
     *
     * <p>刻意<b>不</b>传 {@code response_format=json_object}：不少自建/开源网关没有实现该字段，
     * 传了反而 400；这里改用「提示词约束 + 解析时剥离 Markdown 代码块」的兼容写法。</p>
     *
     * @return 模型结论；任何失败返回 null，由调用方降级
     */
    private ModerationResult callModel(String text) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", model);
            payload.put("temperature", 0);
            payload.put("messages", List.of(
                    Map.of("role", "system", "content", SYSTEM_PROMPT),
                    Map.of("role", "user", "content", abbreviate(text, MODEL_INPUT_LIMIT))));

            ResponseEntity<String> response = restClient.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .headers(headers -> {
                        if (StringUtils.hasText(apiKey)) {
                            headers.setBearerAuth(apiKey);
                        }
                    })
                    .retrieve()
                    .toEntity(String.class);

            return parseModelResult(response.getBody());
        } catch (Exception ex) {
            // 超时、连接失败、4xx/5xx 都走这里；只记一行 warn，不打印堆栈污染日志
            log.warn("内容审核模型调用异常: {}", ex.getMessage());
            return null;
        }
    }

    /** 解析模型的 {@code choices[0].message.content}，并剥离可能的 Markdown 代码块。 */
    private ModerationResult parseModelResult(String responseBody) {
        if (!StringUtils.hasText(responseBody)) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            if (!StringUtils.hasText(content)) {
                log.warn("内容审核模型响应缺少 choices[0].message.content");
                return null;
            }
            JsonNode result = objectMapper.readTree(stripToJsonObject(content));
            // risk 缺失时按 0.5 处理（转人工），宁可多审一次也不误放
            double risk = result.path("risk").asDouble(0.5);
            double score = clamp01(1.0 - risk);
            String rawAction = result.path("action").asText("");
            String reason = result.path("reason").asText("");
            if (!StringUtils.hasText(reason)) {
                reason = "模型未给出理由";
            }
            String action = actionOf(score);
            if (StringUtils.hasText(rawAction) && !rawAction.equalsIgnoreCase(toModelAction(action))) {
                log.debug("模型 action={} 与分数推导结果 {} 不一致，以分数为准", rawAction, action);
            }
            return new ModerationResult(score, action, "AI 审核：" + abbreviate(reason, 120), SOURCE_MODEL);
        } catch (Exception ex) {
            log.warn("解析内容审核模型响应失败: {}", ex.getMessage());
            return null;
        }
    }

    /** 构造模型客户端；未启用或未配置地址时返回 null，表示「只跑规则层」。 */
    private RestClient buildRestClient(boolean enabled, String apiBase) {
        if (!enabled) {
            log.info("内容审核模型层未启用（app.ai.moderation.enabled=false），仅使用本地规则");
            return null;
        }
        if (!StringUtils.hasText(apiBase)) {
            log.info("未配置环境变量 MODERATION_API_BASE，跳过模型审核，仅使用本地规则");
            return null;
        }
        String base = apiBase.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        try {
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(MODEL_TIMEOUT_MS);
            factory.setReadTimeout(MODEL_TIMEOUT_MS);
            RestClient client = RestClient.builder()
                    .baseUrl(base)
                    .requestFactory(factory)
                    .build();
            log.info("内容审核模型层已启用: base={}, model={}, timeout={}ms", base, model, MODEL_TIMEOUT_MS);
            return client;
        } catch (Exception ex) {
            // 地址写错不能让应用起不来：降级为纯规则审核
            log.warn("初始化内容审核模型客户端失败，降级为本地规则: {}", ex.getMessage());
            return null;
        }
    }

    private static Rule rule(String name, String regex, double score, String reason) {
        return new Rule(name, Pattern.compile(regex, Pattern.CASE_INSENSITIVE), score, reason);
    }

    /** 安全分 → 帖子状态，全类唯一的映射入口，避免阈值散落在各处。 */
    private static String actionOf(double score) {
        if (score >= PUBLISH_THRESHOLD) {
            return ACTION_PUBLISHED;
        }
        if (score >= REJECT_THRESHOLD) {
            return ACTION_PENDING;
        }
        return ACTION_REJECTED;
    }

    /** 内部状态 → 模型提示词里的动作名，仅用于日志对比。 */
    private static String toModelAction(String action) {
        return switch (action) {
            case ACTION_PUBLISHED -> "APPROVE";
            case ACTION_REJECTED -> "REJECT";
            default -> "PENDING";
        };
    }

    private static double clamp01(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static String abbreviate(String text, int max) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max) + "…";
    }

    /** 从模型输出里截出最外层 JSON 对象，兼容 ```json 代码块包裹。 */
    private static String stripToJsonObject(String raw) {
        String text = raw.trim();
        if (text.startsWith("```")) {
            int firstLineBreak = text.indexOf('\n');
            if (firstLineBreak > 0) {
                text = text.substring(firstLineBreak + 1);
            }
            int closingFence = text.lastIndexOf("```");
            if (closingFence >= 0) {
                text = text.substring(0, closingFence);
            }
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) {
            text = text.substring(start, end + 1);
        }
        return text.trim();
    }

    /**
     * 审核结论。
     *
     * @param score  安全分 0~1，越大越安全
     * @param action 帖子目标状态：PUBLISHED / PENDING / REJECTED
     * @param reason 可读判定理由，会写入 {@code post.audit_reason}
     * @param source 判定来源：RULE（仅规则）/ MODEL（模型参与且更严格）
     */
    public record ModerationResult(double score, String action, String reason, String source) {

        public boolean published() {
            return ACTION_PUBLISHED.equals(action);
        }

        public boolean rejected() {
            return ACTION_REJECTED.equals(action);
        }
    }

    /** 一条本地规则：命名 + 正则 + 命中后的安全分 + 人话解释。 */
    private record Rule(String name, Pattern pattern, double score, String reason) {
    }
}
