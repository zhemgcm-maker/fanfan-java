package org.example.fanfan.service;

import java.util.LinkedHashMap;
import java.util.Map;

import org.example.fanfan.common.ApiException;
import org.example.fanfan.pojo.LoginUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

@Service
public class AiChatService {

    private final LlmProxyService llmProxyService;
    private final UserDataService userDataService;
    private final ObjectMapper objectMapper;

    public AiChatService(
            LlmProxyService llmProxyService,
            UserDataService userDataService,
            ObjectMapper objectMapper
    ) {
        this.llmProxyService = llmProxyService;
        this.userDataService = userDataService;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> chat(LoginUser user, JsonNode body) {
        JsonNode inputMessages = body == null ? null : body.path("messages");
        if (inputMessages == null || !inputMessages.isArray() || inputMessages.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "messages 不能为空");
        }

        JsonNode profile = userDataService.getProfile(user.id());
        ArrayNode messages = objectMapper.createArrayNode();
        messages.addObject()
                .put("role", "system")
                .put("content", systemPrompt(profile));

        int start = Math.max(0, inputMessages.size() - 12);
        for (int index = start; index < inputMessages.size(); index++) {
            JsonNode source = inputMessages.path(index);
            String role = source.path("role").asText("");
            String content = source.path("content").asText("");
            if (!"assistant".equals(role) && !"user".equals(role)) {
                continue;
            }
            if (!content.isBlank()) {
                messages.addObject()
                        .put("role", role)
                        .put("content", content.length() > 4000
                                ? content.substring(0, 4000)
                                : content);
            }
        }

        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("model", body.path("model").asText("deepseek-chat"));
        payload.put("temperature", 0.8);
        payload.put("max_tokens", 1400);
        payload.set("messages", messages);

        Map<String, Object> upstream = llmProxyService.chat(payload);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("text", upstream.getOrDefault("text", ""));
        response.put("model", upstream.getOrDefault("model", "deepseek-chat"));
        response.put("ms", upstream.getOrDefault("ms", 0));
        response.put("usage", upstream.get("usage"));
        return response;
    }

    private String systemPrompt(JsonNode profile) {
        String allergies = profile == null
                ? "没有"
                : profile.path("allergies").toString();
        String tastes = profile == null
                ? "没有"
                : profile.path("tastes").toString();
        return """
                你是「饭饭」，只聊饮食的中文助手。
                你可以介绍菜系、菜品、点餐搭配和预算建议。
                不要编造具体店名、地址、电话、营业时间和菜单价格。
                用户想具体到哪家店吃什么时，提醒他点击“根据聊天推荐菜”。
                默认 120 字以内，手机阅读优先，不用 Markdown 表格或代码块。
                用户忌口：%s
                用户口味：%s
                """.formatted(allergies, tastes);
    }
}
