package org.example.fanfan.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.example.fanfan.common.RequestAttributeConstants;
import org.example.fanfan.pojo.LoginUser;
import org.example.fanfan.service.UserDataService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api")
public class UserDataController {

    private final UserDataService userDataService;
    private final ObjectMapper objectMapper;

    public UserDataController(
            UserDataService userDataService,
            ObjectMapper objectMapper
    ) {
        this.userDataService = userDataService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/profile")
    public Map<String, Object> getProfile(
            @RequestAttribute(RequestAttributeConstants.LOGIN_USER) LoginUser user
    ) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("profile", userDataService.getProfile(user.id()));
        return response;
    }

    @PutMapping("/profile")
    public Map<String, Object> putProfile(
            @RequestAttribute(RequestAttributeConstants.LOGIN_USER) LoginUser user,
            @RequestBody JsonNode body
    ) {
        userDataService.putProfile(user.id(), body.path("profile"));
        return Map.of("ok", true);
    }

    @GetMapping("/settings")
    public Map<String, Object> getSettings(
            @RequestAttribute(RequestAttributeConstants.LOGIN_USER) LoginUser user
    ) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("settings", userDataService.getSettings(user.id()));
        return response;
    }

    @PutMapping("/settings")
    public Map<String, Object> putSettings(
            @RequestAttribute(RequestAttributeConstants.LOGIN_USER) LoginUser user,
            @RequestBody JsonNode body
    ) {
        userDataService.putSettings(user.id(), body.path("settings"));
        return Map.of("ok", true);
    }
}
