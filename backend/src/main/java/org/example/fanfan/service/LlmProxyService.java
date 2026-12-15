package org.example.fanfan.service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.example.fanfan.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

@Service
public class LlmProxyService {

    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final RestClient client;

    public LlmProxyService(
            ObjectMapper objectMapper,
            @Value("${app.llm.base-url}") String baseUrl,
            @Value("${app.llm.api-key:}") String apiKey,
            @Value("${app.llm.connect-timeout-seconds}") int connectTimeoutSeconds,
            @Value("${app.llm.read-timeout-seconds}") int readTimeoutSeconds
    ) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey == null ? "" : apiKey;

        SimpleClientHttpRequestFactory requestFactory =
                new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(connectTimeoutSeconds));
        requestFactory.setReadTimeout(Duration.ofSeconds(readTimeoutSeconds));

        this.client = RestClient.builder()
                .baseUrl(baseUrl.replaceAll("/+$", ""))
                .requestFactory(requestFactory)
                .build();
    }

    public Map<String, Object> chat(JsonNode requestBody) {
        if (apiKey.isBlank()) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "服务器还没配置 DEEPSEEK_API_KEY"
            );
        }
        if (requestBody == null || !requestBody.path("messages").isArray()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "messages 不能为空");
        }

        ObjectNode payload = objectMapper.createObjectNode();
        String requestedModel = requestBody.path("model").asText("deepseek-chat");
        payload.put("model", requestedModel.isBlank() ? "deepseek-chat" : requestedModel);
        payload.put(
                "temperature",
                requestBody.path("temperature").isNumber()
                        ? requestBody.path("temperature").asDouble()
                        : 0.7
        );
        payload.put(
                "max_tokens",
                requestBody.path("max_tokens").isNumber()
                        ? requestBody.path("max_tokens").asInt()
                        : 4096
        );
        payload.set("messages", requestBody.path("messages"));

        JsonNode tools = requestBody.path("tools");
        if (tools.isArray() && !tools.isEmpty()) {
            payload.set("tools", tools);
            payload.put(
                    "tool_choice",
                    requestBody.path("tool_choice").asText("auto")
            );
        }

        long startedAt = System.currentTimeMillis();
        String rawResponse;
        try {
            rawResponse = client.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .body(payload.toString())
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException exception) {
            int status = exception.getStatusCode().value();
            String hint = status == 401 ? "（服务器 Key 无效）"
                    : status == 402 ? "（余额不足）"
                    : status == 429 ? "（请求太频繁）" : "";
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "大模型返回 HTTP " + status + hint
            );
        } catch (Exception exception) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "连不上 DeepSeek：" + exception.getMessage()
            );
        }

        JsonNode upstream;
        try {
            upstream = objectMapper.readTree(rawResponse);
        } catch (JsonProcessingException exception) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "大模型返回了无法解析的内容");
        }

        JsonNode message = upstream.path("choices").path(0).path("message");
        JsonNode usage = upstream.path("usage");

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("text", message.path("content").asText("").trim());
        response.put("reasoning", message.path("reasoning_content").asText("").trim());
        response.put(
                "tool_calls",
                message.path("tool_calls").isArray()
                        ? message.path("tool_calls")
                        : objectMapper.createArrayNode()
        );
        response.put("model", upstream.path("model").asText(requestedModel));
        response.put("ms", System.currentTimeMillis() - startedAt);
        if (usage.isObject()) {
            Map<String, Object> usageOut = new LinkedHashMap<>();
            usageOut.put("prompt", usage.path("prompt_tokens").asInt());
            usageOut.put("completion", usage.path("completion_tokens").asInt());
            response.put("usage", usageOut);
        } else {
            response.put("usage", null);
        }
        return response;
    }

    public boolean isConfigured() {
        return !apiKey.isBlank();
    }
}
