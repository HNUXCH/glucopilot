package com.glucopilot.ai.support;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * SSE 会话封装。
 *
 * <p>解决三个实际问题：</p>
 * <ol>
 *   <li><b>客户端断连</b>：浏览器关闭标签页后 {@code emitter.send} 抛 IOException，
 *       用 {@code closed} 标志短路，避免继续消耗 LLM 调用与日志风暴。</li>
 *   <li><b>事件格式统一</b>：所有事件都是 {@code event: name} + {@code data: {json}} 结构。</li>
 *   <li><b>幂等收尾</b>：{@code complete()} 只生效一次，防止 done 之后又发 error。</li>
 * </ol>
 */
@Slf4j
public class SseSession {

    private final SseEmitter emitter;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final long startNanos = System.nanoTime();

    /** 单次写入超过该毫秒数即判定为慢客户端；<=0 关闭检测 */
    private final long slowThresholdMs;
    /** 慢客户端回调（打点/告警），可为 null */
    private final java.util.function.LongConsumer slowClientListener;

    public SseSession(SseEmitter emitter) {
        this(emitter, 0, null);
    }

    public SseSession(SseEmitter emitter, long slowThresholdMs,
                      java.util.function.LongConsumer slowClientListener) {
        this.emitter = emitter;
        this.slowThresholdMs = slowThresholdMs;
        this.slowClientListener = slowClientListener;
    }

    public SseEmitter emitter() {
        return emitter;
    }

    public boolean isClosed() {
        return closed.get();
    }

    public long elapsedMillis() {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    /**
     * 发送一个事件。
     *
     * @return false 表示客户端已断开，调用方应尽快终止后续处理
     */
    public boolean emit(String event, Map<String, Object> payload) {
        if (closed.get()) {
            return false;
        }
        long begin = System.nanoTime();
        try {
            emitter.send(SseEmitter.event().name(event).data(payload, org.springframework.http.MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException ex) {
            markClosed("发送失败: " + ex.getMessage());
            return false;
        }

        // 背压：客户端读得慢时 send 会阻塞在 socket 缓冲区，一个慢客户端能占住工作线程，
        // 所以单次写入超过阈值直接断开，把线程让给正常用户。
        long cost = (System.nanoTime() - begin) / 1_000_000;
        if (slowThresholdMs > 0 && cost > slowThresholdMs) {
            if (slowClientListener != null) {
                slowClientListener.accept(cost);
            }
            markClosed("慢客户端：单次写入 " + cost + "ms 超过阈值 " + slowThresholdMs + "ms");
            return false;
        }
        return true;
    }

    public boolean emit(String event, Object payload) {
        if (payload instanceof Map<?, ?> map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> casted = (Map<String, Object>) map;
            return emit(event, casted);
        }
        Map<String, Object> wrapper = new LinkedHashMap<>();
        wrapper.put("data", payload);
        return emit(event, wrapper);
    }

    public void complete() {
        if (closed.compareAndSet(false, true)) {
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // 客户端已断开时 complete 也会抛异常，忽略即可
            }
        }
    }

    public void completeWithError(int code, String message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("code", code);
        payload.put("message", message);
        emit("error", payload);
        complete();
    }

    public void markClosed(String reason) {
        if (closed.compareAndSet(false, true)) {
            log.debug("SSE 会话关闭: {}", reason);
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // ignore
            }
        }
    }
}
