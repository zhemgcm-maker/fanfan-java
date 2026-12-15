package org.example.fanfan.controller;

import java.util.Map;

import org.example.fanfan.service.LlmProxyService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/llm")
public class LlmController {

    private final LlmProxyService llmProxyService;

    public LlmController(LlmProxyService llmProxyService) {
        this.llmProxyService = llmProxyService;
    }

    @PostMapping
    public Map<String, Object> chat(@RequestBody JsonNode body) {
        return llmProxyService.chat(body);
    }
}
