package com.glucopilot.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.glucopilot.ai.dto.AiDtos;
import com.glucopilot.ai.entity.AiConversation;
import com.glucopilot.ai.entity.AiFeedback;
import com.glucopilot.ai.entity.AiMessage;
import com.glucopilot.ai.mapper.AiConversationMapper;
import com.glucopilot.ai.mapper.AiFeedbackMapper;
import com.glucopilot.ai.mapper.AiMessageMapper;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.exception.BizException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 回答反馈：点赞/点踩落库，点踩样本构成 badcase 池。
 *
 * <p>这条链路的价值不在"收集情绪"，而在**把线上问题变成可回归的用例**：
 * 运营端能看到点踩集中在哪类问题上，并把典型样本导出成评测集草稿（Q18 的评测闭环）。</p>
 */
@Service
public class AiFeedbackService {

    /** 允许的点踩原因，避免前端随便传字符串导致统计口径混乱 */
    private static final Set<String> REASONS = Set.of(
            "NOT_RELEVANT",   // 答非所问
            "WRONG_FACT",     // 事实错误
            "TOO_LONG",       // 太啰嗦
            "UNSAFE",         // 有风险/不当建议
            "OTHER");

    private final AiFeedbackMapper feedbackMapper;
    private final AiMessageMapper messageMapper;
    private final AiConversationMapper conversationMapper;

    public AiFeedbackService(AiFeedbackMapper feedbackMapper,
                             AiMessageMapper messageMapper,
                             AiConversationMapper conversationMapper) {
        this.feedbackMapper = feedbackMapper;
        this.messageMapper = messageMapper;
        this.conversationMapper = conversationMapper;
    }

    /**
     * 提交反馈（幂等：同一患者对同一消息重复提交时覆盖）。
     */
    @Transactional
    public AiDtos.FeedbackVO submit(Long patientId, Long messageId, AiDtos.FeedbackReq req) {
        AiMessage message = messageMapper.selectById(messageId);
        if (message == null || !"assistant".equals(message.getRole())) {
            throw BizException.notFound("AI 回答");
        }

        AiConversation conversation = conversationMapper.selectById(message.getConversationId());
        // 只能评价自己的会话，避免越权探测别人的回答内容
        if (conversation == null || !patientId.equals(conversation.getPatientId())) {
            throw BizException.notFound("AI 回答");
        }

        int rating = req.rating();
        if (rating != 1 && rating != -1) {
            throw new BizException(ErrorCode.BAD_REQUEST);
        }
        String reason = null;
        if (rating == -1) {
            reason = req.reason() == null || req.reason().isBlank() ? "OTHER" : req.reason();
            if (!REASONS.contains(reason)) {
                throw new BizException(ErrorCode.BAD_REQUEST);
            }
        }

        AiFeedback existing = feedbackMapper.selectOne(new LambdaQueryWrapper<AiFeedback>()
                .eq(AiFeedback::getMessageId, messageId)
                .eq(AiFeedback::getPatientId, patientId));

        AiFeedback record = existing == null ? new AiFeedback() : existing;
        record.setMessageId(messageId);
        record.setConversationId(message.getConversationId());
        record.setPatientId(patientId);
        record.setRating(rating);
        record.setReason(reason);
        record.setComment(truncate(req.comment(), 500));
        record.setUpdatedAt(LocalDateTime.now());

        if (existing == null) {
            record.setCreatedAt(LocalDateTime.now());
            feedbackMapper.insert(record);
        } else {
            feedbackMapper.updateById(record);
        }
        return new AiDtos.FeedbackVO(record.getId(), messageId, rating, reason, record.getComment());
    }

    /**
     * 运营端：分页查看反馈（可按 rating 过滤），并把问题/答案回查出来。
     */
    public com.glucopilot.common.api.PageResult<AiDtos.FeedbackDetailVO> page(long page, long size, Integer rating) {
        LambdaQueryWrapper<AiFeedback> wrapper = new LambdaQueryWrapper<>();
        if (rating != null) {
            wrapper.eq(AiFeedback::getRating, rating);
        }
        wrapper.orderByDesc(AiFeedback::getUpdatedAt);

        Page<AiFeedback> result = feedbackMapper.selectPage(new Page<>(page, Math.min(size, 50)), wrapper);
        return com.glucopilot.common.api.PageResult.of(result, this::toDetail);
    }

    /**
     * 运营端：近 N 天的反馈概览。
     */
    public Map<String, Object> stats(int days) {
        LocalDateTime from = LocalDateTime.now().minusDays(Math.max(days, 1));
        long good = 0;
        long bad = 0;
        for (Map<String, Object> row : feedbackMapper.countByRating(from)) {
            long cnt = ((Number) row.get("cnt")).longValue();
            int rating = ((Number) row.get("rating")).intValue();
            if (rating > 0) {
                good += cnt;
            } else {
                bad += cnt;
            }
        }
        List<Map<String, Object>> reasons = new ArrayList<>();
        for (Map<String, Object> row : feedbackMapper.countNegativeByReason(from)) {
            Map<String, Object> item = new HashMap<>();
            item.put("reason", row.get("reason"));
            item.put("count", ((Number) row.get("cnt")).longValue());
            reasons.add(item);
        }
        long total = good + bad;
        Map<String, Object> payload = new HashMap<>();
        payload.put("days", days);
        payload.put("total", total);
        payload.put("good", good);
        payload.put("bad", bad);
        payload.put("goodRate", total == 0 ? 0.0 : Math.round(good * 10000.0 / total) / 10000.0);
        payload.put("badReasons", reasons);
        return payload;
    }

    /**
     * 导出为评测用例草稿：问题 + 期望文档（取自该回答实际命中的第一段）。
     *
     * <p>只是草稿——期望答案与必备关键词仍需人工补，因为"点踩"只说明不好，
     * 并不告诉我们应该答什么。</p>
     */
    public List<Map<String, Object>> exportGoldenDrafts(int limit) {
        List<AiFeedback> bads = feedbackMapper.selectList(new LambdaQueryWrapper<AiFeedback>()
                .eq(AiFeedback::getRating, -1)
                .orderByDesc(AiFeedback::getUpdatedAt)
                .last("LIMIT " + Math.min(limit, 50)));

        List<Map<String, Object>> drafts = new ArrayList<>();
        for (AiFeedback item : bads) {
            AiDtos.FeedbackDetailVO detail = toDetail(item);
            Map<String, Object> draft = new HashMap<>();
            draft.put("query", detail.question());
            draft.put("expected_docs", detail.retrievedDocs());
            draft.put("intent", detail.intent());
            draft.put("difficulty", "medium");
            draft.put("should_refuse", false);
            draft.put("expected_tool", null);
            draft.put("must_include", List.of());
            draft.put("note", "来自线上点踩："
                    + (detail.reason() == null ? "OTHER" : detail.reason())
                    + (detail.comment() == null || detail.comment().isBlank() ? "" : "（" + detail.comment() + "）"));
            drafts.add(draft);
        }
        return drafts;
    }

    // ------------------------------------------------------------------ 内部

    private AiDtos.FeedbackDetailVO toDetail(AiFeedback item) {
        AiMessage answer = messageMapper.selectById(item.getMessageId());
        String question = findQuestion(answer);
        List<String> docs = parseDocIds(answer == null ? null : answer.getRetrievedChunks());
        return new AiDtos.FeedbackDetailVO(
                item.getId(),
                item.getMessageId(),
                item.getPatientId(),
                item.getRating(),
                item.getReason(),
                item.getComment(),
                truncate(question, 200),
                truncate(answer == null ? null : answer.getContent(), 400),
                answer == null ? null : answer.getIntent(),
                docs,
                item.getUpdatedAt() == null ? null : item.getUpdatedAt().toString());
    }

    /** 助手消息的前一条用户消息就是这轮的问题。 */
    private String findQuestion(AiMessage answer) {
        if (answer == null) {
            return null;
        }
        List<AiMessage> recent = messageMapper.selectRecent(answer.getConversationId(), 20);
        AiMessage found = null;
        for (AiMessage msg : recent) {
            if ("user".equals(msg.getRole()) && msg.getSequenceNo() != null
                    && answer.getSequenceNo() != null
                    && msg.getSequenceNo() < answer.getSequenceNo()) {
                if (found == null || msg.getSequenceNo() > found.getSequenceNo()) {
                    found = msg;
                }
            }
        }
        return found == null ? null : found.getContent();
    }

    private List<String> parseDocIds(String json) {
        List<String> docs = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return docs;
        }
        // 形如 [{"doc_id":"kb-004",...}]，这里只做轻量提取，失败就返回空
        // 落库用的是 Python 侧的 alias（docId），这里同时兼容 snake_case，
        // 免得哪天序列化策略变化又把引用文档弄丢。
        int cursor = 0;
        while (docs.size() < 5) {
            int snake = json.indexOf("\"doc_id\"", cursor);
            int camel = json.indexOf("\"docId\"", cursor);
            int index = snake < 0 ? camel : (camel < 0 ? snake : Math.min(snake, camel));
            if (index < 0) {
                break;
            }
            int start = json.indexOf('"', index + (index == snake ? 8 : 7));
            if (start < 0) {
                break;
            }
            int end = json.indexOf('"', start + 1);
            if (end < 0) {
                break;
            }
            String docId = json.substring(start + 1, end);
            if (!docId.isBlank() && docs.size() < 5 && !docs.contains(docId)) {
                docs.add(docId);
            }
            cursor = end + 1;
        }
        return docs;
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
