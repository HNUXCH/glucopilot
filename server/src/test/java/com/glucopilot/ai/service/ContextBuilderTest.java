package com.glucopilot.ai.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.glucopilot.ai.config.AiProperties;
import com.glucopilot.ai.entity.AiConversation;
import com.glucopilot.ai.entity.AiMessage;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 上下文构造测试 —— 验证滑动窗口与 token 预算。
 */
class ContextBuilderTest {

    private AiProperties properties;
    private ContextBuilder builder;

    @BeforeEach
    void setUp() {
        properties = new AiProperties();
        properties.setContextMaxTurns(3);
        properties.setContextTokenBudget(120);
        properties.setSummarizeAfterTurns(2);
        builder = new ContextBuilder(properties);
    }

    private AiMessage message(long id, int seq, String role, String content) {
        AiMessage m = new AiMessage();
        m.setId(id);
        m.setSequenceNo(seq);
        m.setRole(role);
        m.setContent(content);
        m.setCreatedAt(LocalDateTime.now());
        return m;
    }

    /** 模拟 selectRecent 返回的「时间倒序」列表。 */
    private List<AiMessage> desc(List<AiMessage> chronological) {
        List<AiMessage> copy = new ArrayList<>(chronological);
        java.util.Collections.reverse(copy);
        return copy;
    }

    @Test
    @DisplayName("当前用户消息不应出现在历史里")
    void excludesCurrentMessage() {
        List<AiMessage> asc = List.of(
                message(1, 1, "user", "你好"),
                message(2, 2, "assistant", "你好，我是糖糖"),
                message(3, 3, "user", "今天血糖怎么样"));
        AiConversation conv = new AiConversation();
        conv.setId(1L);

        ContextBuilder.BuiltContext ctx = builder.build(conv, desc(asc), 3L);

        assertThat(ctx.history()).hasSize(2);
        assertThat(ctx.history()).noneMatch(h -> "今天血糖怎么样".equals(h.content()));
    }

    @Test
    @DisplayName("历史消息应按时间正序回传")
    void historyIsChronological() {
        List<AiMessage> asc = List.of(
                message(1, 1, "user", "第一句"),
                message(2, 2, "assistant", "第二句"),
                message(3, 3, "user", "第三句"));
        AiConversation conv = new AiConversation();

        ContextBuilder.BuiltContext ctx = builder.build(conv, desc(asc), null);

        assertThat(ctx.history()).extracting("content")
                .containsExactly("第一句", "第二句", "第三句");
    }

    @Test
    @DisplayName("超出 token 预算时应丢弃最旧的消息，保留最近的")
    void trimsByTokenBudget() {
        List<AiMessage> asc = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            asc.add(message(i, i, i % 2 == 0 ? "assistant" : "user",
                    "这是一段比较长的中文内容用来测试预算控制" + i));
        }
        AiConversation conv = new AiConversation();

        ContextBuilder.BuiltContext ctx = builder.build(conv, desc(asc), null);

        assertThat(ctx.tokens()).isLessThanOrEqualTo(properties.getContextTokenBudget() + 40);
        // 最近的消息必须保留
        assertThat(ctx.history()).isNotEmpty();
        assertThat(ctx.history().get(ctx.history().size() - 1).content()).contains("10");
    }

    @Test
    @DisplayName("摘要应被透传给下游")
    void passesSummary() {
        AiConversation conv = new AiConversation();
        conv.setContextSummary("用户近一周空腹 6.8~7.9，已建议低 GI 早餐。");

        ContextBuilder.BuiltContext ctx = builder.build(conv, List.of(), null);

        assertThat(ctx.summary()).contains("低 GI");
    }

    @Test
    @DisplayName("超过阈值才触发摘要压缩")
    void summarizeThreshold() {
        AiConversation conv = new AiConversation();
        conv.setSummarizedUntil(0);

        assertThat(builder.shouldSummarize(conv, 3)).isFalse();   // 阈值 = 2*2 = 4
        assertThat(builder.shouldSummarize(conv, 4)).isTrue();
    }
}
