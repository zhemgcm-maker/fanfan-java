package org.example.fanfan.service;

import java.net.URI;
import java.time.Duration;
import java.util.Iterator;
import java.util.Map;
import org.example.fanfan.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class AmapProxyService {

    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String baseUrl;
    private final RestClient client;
    private final AmapCacheService amapCacheService;

    public AmapProxyService(
            ObjectMapper objectMapper,
            @Value("${app.amap.base-url}") String baseUrl,
            @Value("${app.amap.api-key:}") String apiKey,
            AmapCacheService amapCacheService,
            @Value("${app.amap.connect-timeout-seconds}") int connectTimeoutSeconds,
            @Value("${app.amap.read-timeout-seconds}") int readTimeoutSeconds
    ) {
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.apiKey = apiKey == null ? "" : apiKey;
        this.amapCacheService = amapCacheService;

        SimpleClientHttpRequestFactory requestFactory =
                new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(connectTimeoutSeconds));
        requestFactory.setReadTimeout(Duration.ofSeconds(readTimeoutSeconds));
        this.client = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    public JsonNode forward(JsonNode body) {
        if (apiKey.isBlank()) {
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "服务器还没配置 AMAP_API_KEY"
            );
        }

        String path = body == null ? "" : body.path("path").asText("");
        if (!path.matches("^/[A-Za-z0-9/_-]+$")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "path 参数不合法");
        }

        JsonNode requestParams = body == null ? null : body.path("params");
        JsonNode params = requestParams != null && requestParams.isObject()
                ? requestParams
                : objectMapper.createObjectNode();

        return amapCacheService.get(
                path,
                params,
                () -> callUpstream(path, params)
        );
    }
    private JsonNode callUpstream(String path, JsonNode params) {
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(baseUrl + path)
                .queryParam("key", apiKey);

        if (params.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = params.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                builder.queryParam(field.getKey(), field.getValue().asText(""));
            }
        }

        URI uri = builder.build().encode().toUri();

        String raw;
        try {
            raw = client.get()
                    .uri(uri)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException exception) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "高德返回 HTTP " + exception.getStatusCode().value()
            );
        } catch (Exception exception) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "连不上高德：" + exception.getMessage()
            );
        }

        try {
            return objectMapper.readTree(raw);
        } catch (JsonProcessingException exception) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "高德返回了无法解析的内容");
        }
    }
}
