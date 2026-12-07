package com.glucopilot.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.glucopilot.ai.entity.AiConversation;
import com.glucopilot.ai.entity.AiMessage;
import com.glucopilot.ai.mapper.AiConversationMapper;
import com.glucopilot.ai.mapper.AiMessageMapper;
import com.glucopilot.common.api.ErrorCode;
import com.glucopilot.common.exception.BizException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 会话与消息的持久化服务。
 *
 * <p>核心职责：</p>
 * <ul>
 *   <li>会话生命周期（创建 / 查询 / 归档 / 删除）；</li>
 *   <li>消息顺序号分配（会话内单调递增，供上下文压缩与审计定位）；</li>
 *   <li>幂等写入（同一 clientMsgId 不重复落库）；</li>
 *   <li>计数与 token 的原子累加。</li>
 * </ul>
 */
@Slf4j
@Service
public class ConversationService {

    private final AiConversationMapper conversationMapper;
    private final AiMessageMapper messageMapper;

    public ConversationService(AiConversationMapper conversationMapper, AiMessageMapper messageMapper) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
    }

    /**
     * 获取或创建会话。传入的 sessionId 不属于当前患者时直接拒绝，防止越权读取他人会话。
     */
    @Transactional(rollbackFor = Exception.class)
    public AiConversation getOrCreate(Long patientId, String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return create(patientId);
        }
        AiConversation existing = conversationMapper.selectBySessionId(sessionId);
        if (existing == null) {
            return create(patientId);
        }
        if (!existing.getPatientId().equals(patientId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "无权访问该会话");
        }
        if (!"ACTIVE".equals(existing.getStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "该会话已归档");
        }
        return existing;
    }

    private AiConversation create(Long patientId) {
        AiConversation conv = new AiConversation();
        conv.setSessionId("s-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        conv.setPatientId(patientId);
        conv.setTitle("新的对话");
        conv.setMessageCount(0);
        conv.setTotalPromptTokens(0);
        conv.setTotalCompletionTokens(0);
        conv.setSummarizedUntil(0);
        conv.setStatus("ACTIVE");
        conv.setLastMessageAt(LocalDateTime.now());
        conversationMapper.insert(conv);
        return conv;
    }

    public AiConversation requireBySession(String sessionId, Long patientId, boolean allowAdmin) {
        AiConversation conv = conversationMapper.selectBySessionId(sessionId);
        if (conv == null) {
            throw BizException.notFound("会话");
        }
        if (!allowAdmin && !conv.getPatientId().equals(patientId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "无权访问该会话");
        }
        return conv;
    }

    public AiMessage findUserMessage(AiConversation conv, String clientMsgId) {
        if (clientMsgId == null || clientMsgId.isBlank()) {
            return null;
        }
        return messageMapper.selectByClientMsgId(conv.getId(), clientMsgId);
    }

    /** 找到某条用户消息对应的助手回复（用于幂等重放）。 */
    public AiMessage findReplyOf(AiConversation conv, int userSequence) {
        List<AiMessage> recent = messageMapper.selectRecent(conv.getId(), 20);
        for (AiMessage m : recent) {
            if ("assistant".equals(m.getRole()) && m.getSequenceNo() == userSequence + 1) {
                return m;
            }
        }
        return null;
    }

    @Transactional(rollbackFor = Exception.class)
    public AiMessage appendUserMessage(AiConversation conv, String content, String clientMsgId) {
        int seq = messageMapper.maxSequence(conv.getId()) + 1;
        AiMessage msg = new AiMessage();
        msg.setConversationId(conv.getId());
        msg.setSessionId(conv.getSessionId());
        msg.setClientMsgId(clientMsgId);
        msg.setSequenceNo(seq);
        msg.setRole("user");
        msg.setContent(content);
        msg.setPromptTokens(0);
        msg.setCompletionTokens(0);
        msg.setLatencyMs(0);
        msg.setFirstTokenMs(0);
        msg.setCreatedAt(LocalDateTime.now());
        messageMapper.insert(msg);

        // 首条用户消息用于生成会话标题
        if (conv.getMessageCount() == null || conv.getMessageCount() == 0) {
            conv.setTitle(autoTitle(content));
            conversationMapper.updateById(conv);
        }
        return msg;
    }

    public AiMessage appendAssistantMessage(AiConversation conv, AssistantPayload payload) {
        int seq = messageMapper.maxSequence(conv.getId()) + 1;
        AiMessage msg = new AiMessage();
        msg.setConversationId(conv.getId());
        msg.setSessionId(conv.getSessionId());
        msg.setSequenceNo(seq);
        msg.setRole("assistant");
        msg.setContent(payload.content());
        msg.setIntent(payload.intent());
        msg.setRetrievedChunks(payload.retrievedChunks());
        msg.setToolCalls(payload.toolCalls());
        msg.setPromptTokens(payload.promptTokens());
        msg.setCompletionTokens(payload.completionTokens());
        msg.setLatencyMs(payload.latencyMs());
        msg.setFirstTokenMs(payload.firstTokenMs());
        msg.setModel(payload.model());
        msg.setProvider(payload.provider());
        msg.setFinishReason(payload.finishReason());
        msg.setErrorCode(payload.errorCode());
        msg.setCreatedAt(LocalDateTime.now());
        messageMapper.insert(msg);
        return msg;
    }

    /** 原子累加会话统计，避免并发下读改写覆盖。 */
    public void accumulate(AiConversation conv, int messages, int promptTokens, int completionTokens) {
        conversationMapper.accumulate(conv.getId(), messages, promptTokens, completionTokens, LocalDateTime.now());
    }

    public void updateSummary(Long conversationId, String summary, int summarizedUntil) {
        AiConversation patch = new AiConversation();
        patch.setId(conversationId);
        patch.setContextSummary(summary);
        patch.setSummarizedUntil(summarizedUntil);
        conversationMapper.updateById(patch);
    }

    public Page<AiConversation> pageByPatient(Long patientId, long page, long size) {
        return conversationMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<AiConversation>()
                        .eq(AiConversation::getPatientId, patientId)
                        .orderByDesc(AiConversation::getLastMessageAt));
    }

    public Page<AiConversation> pageAll(Long patientId, long page, long size) {
        return conversationMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<AiConversation>()
                        .eq(patientId != null, AiConversation::getPatientId, patientId)
                        .orderByDesc(AiConversation::getLastMessageAt));
    }

    public List<AiMessage> messages(Long conversationId) {
        return messageMapper.selectAllOrdered(conversationId);
    }

    public List<AiMessage> recentMessages(Long conversationId, int limit) {
        return messageMapper.selectRecent(conversationId, limit);
    }

    @Transactional(rollbackFor = Exception.class)
    public void archive(AiConversation conv) {
        conv.setStatus("ARCHIVED");
        conversationMapper.updateById(conv);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(AiConversation conv) {
        conversationMapper.deleteById(conv.getId());
    }

    public AiConversation bySession(String sessionId) {
        return conversationMapper.selectBySessionId(sessionId);
    }

    /** 患者当日已发起的对话轮数，用于每日配额校验。 */
    public long countUserMessagesToday(Long patientId, LocalDateTime dayStart) {
        return messageMapper.countUserMessagesByPatientSince(patientId, dayStart);
    }

    private String autoTitle(String content) {
        String cleaned = content.replaceAll("[\\r\\n]+", " ").trim();
        return cleaned.length() <= 20 ? cleaned : cleaned.substring(0, 20) + "…";
    }

    /**
     * 助手消息落库载荷。
     */
    public record AssistantPayload(String content,
                                   String intent,
                                   String retrievedChunks,
                                   String toolCalls,
                                   int promptTokens,
                                   int completionTokens,
                                   int latencyMs,
                                   int firstTokenMs,
                                   String model,
                                   String provider,
                                   String finishReason,
                                   String errorCode) {
    }
}
