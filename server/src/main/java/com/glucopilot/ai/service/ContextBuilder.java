package com.glucopilot.ai.service;

import com.glucopilot.ai.config.AiProperties;
import com.glucopilot.ai.dto.AiDtos;
import com.glucopilot.ai.entity.AiConversation;
import com.glucopilot.ai.entity.AiMessage;
import com.glucopilot.ai.support.TokenEstimator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 上下文窗口构造器 —— 长会话「滚动摘要 + 滑动窗口」压缩策略。
 *
 * <p>问题：多轮对话如果每次都把全部历史塞给模型，token 成本会线性上升，
 * 超过上下文窗口后还会直接报错。</p>
 *
 * <p>策略（两级）：</p>
 * <ol>
 *   <li><b>滚动摘要</b>：当会话轮次超过阈值时，把较早的消息压缩成一段 200 字以内的摘要
 *       持久化到 {@code ai_conversation.context_summary}，后续只带摘要不带原文；</li>
 *   <li><b>滑动窗口 + token 预算</b>：在摘要之外，从最新消息往前取，直到达到
 *       {@code contextTokenBudget} 为止，保证不超限。</li>
 * </ol>
 *
 * <p>这样即使聊了 200 轮，每次请求的上下文仍然稳定在预算内，且关键信息（过敏史、
 * 目标区间、既往结论）不会丢。</p>
 */
@Slf4j
@Service
public class ContextBuilder {

    private final AiProperties properties;

    public ContextBuilder(AiProperties properties) {
        this.properties = properties;
    }

    /**
     * @param conversation 当前会话（提供摘要）
     * @param recentDesc   最近消息，按时间倒序
     * @param currentMsgId 当前这条用户消息的 ID，需要从历史中排除
     */
    public BuiltContext build(AiConversation conversation, List<AiMessage> recentDesc, Long currentMsgId) {
        List<AiMessage> chronological = new ArrayList<>(recentDesc);
        Collections.reverse(chronological);

        List<AiMessage> filtered = new ArrayList<>();
        for (AiMessage m : chronological) {
            if (currentMsgId != null && currentMsgId.equals(m.getId())) {
                continue;
            }
            if (!"user".equals(m.getRole()) && !"assistant".equals(m.getRole())) {
                continue;
            }
            if (m.getContent() == null || m.getContent().isBlank()) {
                continue;
            }
            filtered.add(m);
        }

        int budget = properties.getContextTokenBudget();
        int summaryTokens = TokenEstimator.estimate(conversation.getContextSummary());

        // 从最新往前挑，直到超出预算
        List<AiDtos.AiHistoryMessage> picked = new ArrayList<>();
        int used = summaryTokens;
        int maxTurns = properties.getContextMaxTurns();
        for (int i = filtered.size() - 1; i >= 0 && picked.size() < maxTurns * 2; i--) {
            AiMessage m = filtered.get(i);
            int cost = TokenEstimator.estimate(m.getContent());
            if (used + cost > budget && !picked.isEmpty()) {
                break;
            }
            used += cost;
            picked.add(new AiDtos.AiHistoryMessage(m.getRole(), m.getContent()));
        }
        Collections.reverse(picked);

        log.debug("上下文构造完成: 消息 {} 条, 估算 token {} / 预算 {}", picked.size(), used, budget);
        return new BuiltContext(conversation.getContextSummary(), picked, used);
    }

    /** 是否该触发一次摘要压缩。 */
    public boolean shouldSummarize(AiConversation conversation, int totalMessages) {
        int threshold = properties.getSummarizeAfterTurns() * 2;
        Integer summarizedUntil = conversation.getSummarizedUntil() == null ? 0 : conversation.getSummarizedUntil();
        return totalMessages >= threshold && totalMessages - summarizedUntil >= threshold / 2;
    }

    /** 取出待摘要的旧消息（已摘要过的部分不再重复处理）。 */
    public List<AiDtos.AiHistoryMessage> summaryCandidates(List<AiMessage> all, int summarizedUntil, int keepRecent) {
        List<AiDtos.AiHistoryMessage> candidates = new ArrayList<>();
        int limit = Math.max(0, all.size() - keepRecent);
        for (int i = 0; i < limit; i++) {
            AiMessage m = all.get(i);
            if (m.getSequenceNo() == null || m.getSequenceNo() <= summarizedUntil) {
                continue;
            }
            if (m.getContent() == null || m.getContent().isBlank()) {
                continue;
            }
            candidates.add(new AiDtos.AiHistoryMessage(m.getRole(), m.getContent()));
        }
        return candidates;
    }

    /**
     * 构造结果。
     *
     * @param summary 历史摘要（可为 null）
     * @param history 按时间正序的历史消息
     * @param tokens  估算 token 数
     */
    public record BuiltContext(String summary, List<AiDtos.AiHistoryMessage> history, int tokens) {
    }
}
