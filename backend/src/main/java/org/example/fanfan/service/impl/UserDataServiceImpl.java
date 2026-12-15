package org.example.fanfan.service.impl;

import org.example.fanfan.mapper.UserDataMapper;
import org.example.fanfan.service.UserDataService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class UserDataServiceImpl implements UserDataService {

    private final UserDataMapper userDataMapper;
    private final ObjectMapper objectMapper;

    public UserDataServiceImpl(
            UserDataMapper userDataMapper,
            ObjectMapper objectMapper
    ) {
        this.userDataMapper = userDataMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    public JsonNode getProfile(String userId) {
        return parseOrDefault(userDataMapper.findProfile(userId));
    }

    @Override
    public void putProfile(String userId, JsonNode profile) {
        putJson(userId, writeJson(profile), true);
    }

    @Override
    public JsonNode getSettings(String userId) {
        return parseOrDefault(userDataMapper.findSettings(userId));
    }

    @Override
    public void putSettings(String userId, JsonNode settings) {
        putJson(userId, writeJson(settings), false);
    }

    private void putJson(String userId, String data, boolean profile) {
        int updated = profile
                ? userDataMapper.updateProfile(userId, data)
                : userDataMapper.updateSettings(userId, data);
        if (updated == 1) {
            return;
        }

        try {
            if (profile) {
                userDataMapper.insertProfile(userId, data);
            } else {
                userDataMapper.insertSettings(userId, data);
            }
        } catch (DuplicateKeyException exception) {
            if (profile) {
                userDataMapper.updateProfile(userId, data);
            } else {
                userDataMapper.updateSettings(userId, data);
            }
        }
    }

    private String writeJson(JsonNode value) {
        try {
            return objectMapper.writeValueAsString(
                    value == null || value.isNull() ? objectMapper.createObjectNode() : value
            );
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("用户数据格式不正确", exception);
        }
    }

    private JsonNode parseOrDefault(String data) {
        if (data == null || data.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(data);
        } catch (JsonProcessingException exception) {
            return objectMapper.createObjectNode();
        }
    }
}
