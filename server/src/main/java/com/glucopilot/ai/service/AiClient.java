package com.glucopilot.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.glucopilot.ai.config.AiProperties;
import com.glucopilot.ai.dto.AiDtos;
import com.glucopilot.common.web.TraceIds;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Python AI 服务的 HTTP 客户端。
 *
 * <p>使用 JDK 17 内置的 {@link HttpClient}，零额外依赖地消费 SSE 流。
 * 相比 WebClient 更轻量，且连接复用由 HttpClient 内部连接池保障。</p>
 */
@Slf4j
@Service
public class AiClient {

    /** SSE 事件回调。data 为解析后的 JSON 节点。 */
    @FunctionalInterface
    public interface EventConsumer {
        /**
         * @return false 表示下游已不需要更多事件（例如客户端断开），应立即中断读取
         */
        boolean onEvent(String event, JsonNode data);
    }

    public static class AiServiceException extends RuntimeException {
        private final String code;

        public AiServiceException(String code, String message) {
            super(message);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    private final AiProperties properties;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    /**
     * 出站内部令牌，必须与 Python 侧 INTERNAL_TOKEN、以及本站
     * {@link com.glucopilot.common.web.InternalTokenInterceptor} 校验的值完全一致。
     * 统一读 {@code app.internal.token} 这一个键，避免两处各自取值导致改配置后调用被拒。
     */
    private final String internalToken;

    public AiClient(AiProperties properties,
                    HttpClient aiHttpClient,
                    ObjectMapper objectMapper,
                    @Value("${app.internal.token}") String internalToken) {
        this.properties = properties;
        this.httpClient = aiHttpClient;
        this.objectMapper = objectMapper;
        this.internalToken = internalToken;
    }

    /**
     * 发起流式对话，逐事件回调。
     *
     * @return 是否正常收到 done 事件
     */
    public boolean streamChat(AiDtos.AiChatRequest request, EventConsumer consumer) {
        String body;
        try {
            body = objectMapper.writeValueAsString(request);
        } catch (IOException ex) {
            throw new AiServiceException("SERIALIZE_ERROR", "请求序列化失败");
        }

        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(properties.getBaseUrl() + "/v1/chat/stream"))
                .timeout(properties.getStreamTimeout())
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "text/event-stream")
                .header("X-Internal-Token", internalToken)
                .header(TraceIds.MDC_KEY, TraceIds.current())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        long deadline = System.currentTimeMillis() + properties.getStreamTimeout().toMillis();

        try {
            HttpResponse<InputStream> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                String err = readQuietly(response.body());
                throw new AiServiceException("AI_HTTP_" + response.statusCode(),
                        "AI 服务返回异常状态 " + response.statusCode() + ": " + truncate(err, 200));
            }
            return consumeSse(response.body(), consumer, deadline);
        } catch (IOException ex) {
            throw new AiServiceException("AI_IO_ERROR", "AI 服务连接失败: " + ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AiServiceException("AI_INTERRUPTED", "AI 调用被中断");
        }
    }

    private boolean consumeSse(InputStream inputStream, EventConsumer consumer, long deadline) throws IOException {
        boolean sawDone = false;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            String currentEvent = "message";
            StringBuilder dataBuffer = new StringBuilder();
            String line;

            while ((line = reader.readLine()) != null) {
                if (System.currentTimeMillis() > deadline) {
                    throw new AiServiceException("AI_TIMEOUT", "AI 服务响应超时");
                }
                if (line.isEmpty()) {
                    if (dataBuffer.length() > 0) {
                        if ("done".equals(currentEvent)) {
                            sawDone = true;
                        }
                        boolean keepGoing = dispatch(currentEvent, dataBuffer.toString(), consumer);
                        if (!keepGoing) {
                            // 下游已不需要（客户端断开），立刻停止读取，释放连接
                            break;
                        }
                    }
                    currentEvent = "message";
                    dataBuffer.setLength(0);
                    continue;
                }
                if (line.startsWith(":")) {
                    continue; // 注释 / 心跳
                }
                if (line.startsWith("event:")) {
                    currentEvent = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    if (dataBuffer.length() > 0) {
                        dataBuffer.append('\n');
                    }
                    dataBuffer.append(line.substring(5).trim());
                }
            }
            if (dataBuffer.length() > 0) {
                if ("done".equals(currentEvent)) {
                    sawDone = true;
                }
                dispatch(currentEvent, dataBuffer.toString(), consumer);
            }
        }
        return sawDone;
    }

    private boolean dispatch(String event, String data, EventConsumer consumer) {
        try {
            JsonNode node = data.isEmpty() ? objectMapper.createObjectNode() : objectMapper.readTree(data);
            return consumer.onEvent(event, node);
        } catch (Exception ex) {
            log.warn("解析 SSE 事件失败: event={}, data={}", event, truncate(data, 200));
            return true;
        }
    }

    /**
     * 非流式调用（摘要、检索、评测等）。
     */
    public JsonNode postJson(String path, Object payload) {
        try {
            String body = objectMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(properties.getBaseUrl() + path))
                    .timeout(properties.getReadTimeout())
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("X-Internal-Token", internalToken)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new AiServiceException("AI_HTTP_" + response.statusCode(), "AI 服务异常: " + truncate(response.body(), 200));
            }
            return objectMapper.readTree(response.body());
        } catch (IOException ex) {
            throw new AiServiceException("AI_IO_ERROR", "AI 服务调用失败: " + ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AiServiceException("AI_INTERRUPTED", "AI 调用被中断");
        }
    }

    public JsonNode getJson(String path) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(properties.getBaseUrl() + path))
                    .timeout(Duration.ofSeconds(10))
                    .header("X-Internal-Token", internalToken)
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new AiServiceException("AI_HTTP_" + response.statusCode(), "AI 服务异常");
            }
            return objectMapper.readTree(response.body());
        } catch (IOException ex) {
            throw new AiServiceException("AI_IO_ERROR", "AI 服务调用失败: " + ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AiServiceException("AI_INTERRUPTED", "AI 调用被中断");
        }
    }

    public boolean healthCheck() {
        try {
            JsonNode node = getJson("/health");
            return "UP".equalsIgnoreCase(node.path("status").asText());
        } catch (Exception ex) {
            return false;
        }
    }

    private static String readQuietly(InputStream in) {
        try (InputStream is = in) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return "";
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}
