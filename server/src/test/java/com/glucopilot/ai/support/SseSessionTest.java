package com.glucopilot.ai.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@DisplayName("SSE 会话背压")
class SseSessionTest {

    @Test
    @DisplayName("正常写入不触发慢客户端判定")
    void fastClientStaysOpen() {
        SseEmitter emitter = mock(SseEmitter.class);
        SseSession session = new SseSession(emitter, 200, cost -> {
            throw new AssertionError("不应触发慢客户端");
        });

        assertThat(session.emit("meta", payload())).isTrue();
        assertThat(session.isClosed()).isFalse();
    }

    @Test
    @DisplayName("写入阻塞超过阈值即判定慢客户端并关闭会话")
    void slowClientIsClosed() throws Exception {
        SseEmitter emitter = mock(SseEmitter.class);
        // 模拟 socket 缓冲区满：send 阻塞 60ms
        doAnswer(inv -> {
            Thread.sleep(60);
            return null;
        }).when(emitter).send(any(SseEmitter.SseEventBuilder.class));

        AtomicLong observed = new AtomicLong();
        SseSession session = new SseSession(emitter, 20, observed::set);

        assertThat(session.emit("delta", payload())).isFalse();
        assertThat(session.isClosed()).isTrue();
        assertThat(observed.get()).isGreaterThanOrEqualTo(20L);

        // 关闭后不再尝试写入
        assertThat(session.emit("delta", payload())).isFalse();
    }

    @Test
    @DisplayName("发送异常时关闭会话，不向上抛")
    void sendFailureClosesSession() throws Exception {
        SseEmitter emitter = mock(SseEmitter.class);
        doAnswer(inv -> {
            throw new java.io.IOException("broken pipe");
        }).when(emitter).send(any(SseEmitter.SseEventBuilder.class));

        SseSession session = new SseSession(emitter, 0, null);
        assertThat(session.emit("delta", payload())).isFalse();
        assertThat(session.isClosed()).isTrue();
    }

    private Map<String, Object> payload() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("text", "hello");
        return map;
    }
}
