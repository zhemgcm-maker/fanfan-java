package org.example.fanfan.controller;

import java.util.Map;

import org.example.fanfan.common.RequestAttributeConstants;
import org.example.fanfan.pojo.LoginUser;
import org.example.fanfan.service.AiChatService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/ai")
public class AiChatController {

    private final AiChatService aiChatService;

    public AiChatController(AiChatService aiChatService) {
        this.aiChatService = aiChatService;
    }

    @PostMapping("/chat")
    public Map<String, Object> chat(
            @RequestAttribute(RequestAttributeConstants.LOGIN_USER) LoginUser user,
            @RequestBody JsonNode body
    ) {
        return aiChatService.chat(user, body);
    }
}
