package com.glucopilot.ai.controller;

import com.glucopilot.ai.dto.AiDtos;
import com.glucopilot.ai.entity.AiConversation;
import com.glucopilot.ai.entity.AiMessage;
import com.glucopilot.ai.service.AiChatService;
import com.glucopilot.ai.service.AiFeedbackService;
import com.glucopilot.ai.service.ConversationService;
import com.glucopilot.common.api.ApiResponse;
import com.glucopilot.common.api.PageResult;
import com.glucopilot.common.security.UserContext;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 患者端 AI 健康顾问接口。
 */
@RestController
@RequestMapping("/api/v1/ai")
public class AiChatController {

    private final AiChatService aiChatService;
    private final AiFeedbackService feedbackService;
    private final ConversationService conversationService;

    public AiChatController(AiChatService aiChatService, ConversationService conversationService,
                             AiFeedbackService feedbackService) {
        this.aiChatService = aiChatService;
        this.feedbackService = feedbackService;
        this.conversationService = conversationService;
    }

    /**
     * 流式对话。返回 SSE，事件序列见 docs/api.md。
     *
     * <p>注意：不要给这个接口加全局响应包装（{@code ApiResponse}），
     * 否则会把流式响应变成一次性 JSON。</p>
     */
    @PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> chat(@Valid @RequestBody AiDtos.ChatReq req) {
        Long patientId = UserContext.requirePatientId();
        SseEmitter emitter = aiChatService.chat(patientId, req);
        return ResponseEntity.ok()
                // 关闭 Nginx / 网关的响应缓冲，否则流式会被攒成一坨
                .header("X-Accel-Buffering", "no")
                .header(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform")
                .header(HttpHeaders.CONNECTION, "keep-alive")
                .body(emitter);
    }

    /**
     * 流式接口专属异常处理。
     *
     * <p>为什么单独处理：其余 REST 接口统一返回 HTTP 200 + 业务码，
     * 但 SSE 客户端（浏览器 fetch / EventSource）会根据 HTTP 状态判断是否进入流式解析。
     * 如果并发闸门拒绝时仍返回 200 + JSON，前端会误当成事件流去解析，得到空响应。
     * 因此这里把业务码映射为真实 HTTP 状态，让客户端在建立流之前就能正确失败。</p>
     */
    @ExceptionHandler(com.glucopilot.common.exception.BizException.class)
    public ResponseEntity<ApiResponse<Void>> handleBiz(com.glucopilot.common.exception.BizException ex) {
        HttpStatus status = switch (ex.getCode()) {
            case 42900 -> HttpStatus.TOO_MANY_REQUESTS;
            case 40100 -> HttpStatus.UNAUTHORIZED;
            case 40300 -> HttpStatus.FORBIDDEN;
            case 40900, 40901, 40902 -> HttpStatus.CONFLICT;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status)
                .header(HttpHeaders.CACHE_CONTROL, "no-cache")
                .body(ApiResponse.fail(ex.getCode(), ex.getMessage()));
    }

    @GetMapping("/conversations")
    public ApiResponse<PageResult<AiDtos.ConversationVO>> conversations(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        Long patientId = UserContext.requirePatientId();
        var result = conversationService.pageByPatient(patientId, page, Math.min(size, 100));
        return ApiResponse.ok(PageResult.of(result, this::toVO));
    }

    @GetMapping("/conversations/{sessionId}/messages")
    public ApiResponse<List<AiDtos.MessageVO>> messages(@PathVariable String sessionId) {
        Long patientId = UserContext.requirePatientId();
        AiConversation conv = conversationService.requireBySession(sessionId, patientId, false);
        List<AiDtos.MessageVO> list = conversationService.messages(conv.getId()).stream()
                .filter(m -> "user".equals(m.getRole()) || "assistant".equals(m.getRole()))
                .map(m -> new AiDtos.MessageVO(m.getId(), m.getRole(), m.getContent(), m.getIntent(),
                        m.getCreatedAt() == null ? null : m.getCreatedAt().toString(),
                        null, null, null, null, null, null, null, null))
                .toList();
        return ApiResponse.ok(list);
    }

    @DeleteMapping("/conversations/{sessionId}")
    public ApiResponse<Void> delete(@PathVariable String sessionId) {
        Long patientId = UserContext.requirePatientId();
        AiConversation conv = conversationService.requireBySession(sessionId, patientId, false);
        conversationService.delete(conv);
        return ApiResponse.ok();
    }

    private AiDtos.ConversationVO toVO(AiConversation c) {
        return new AiDtos.ConversationVO(c.getSessionId(), c.getTitle(), c.getMessageCount(), c.getProvider(),
                c.getLastMessageAt() == null ? null : c.getLastMessageAt().toString(), null);
    }

    /**
     * 对某条 AI 回答点赞/点踩。
     *
     * <p>点踩会进入 badcase 池，运营端据此优化检索与 prompt。</p>
     */
    @PostMapping("/messages/{messageId}/feedback")
    public ApiResponse<AiDtos.FeedbackVO> feedback(
            @PathVariable Long messageId,
            @Valid @RequestBody AiDtos.FeedbackReq req) {
        Long patientId = UserContext.requirePatientId();
        return ApiResponse.ok(feedbackService.submit(patientId, messageId, req));
    }
}
