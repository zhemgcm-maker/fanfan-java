package org.example.fanfan.controller;

import org.example.fanfan.service.AmapProxyService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/amap")
public class AmapController {

    private final AmapProxyService amapProxyService;

    public AmapController(AmapProxyService amapProxyService) {
        this.amapProxyService = amapProxyService;
    }

    @PostMapping
    public JsonNode forward(@RequestBody JsonNode body) {
        return amapProxyService.forward(body);
    }
}
