package org.example.fanfan.service;

import com.fasterxml.jackson.databind.JsonNode;

public interface UserDataService {

    JsonNode getProfile(String userId);

    void putProfile(String userId, JsonNode profile);

    JsonNode getSettings(String userId);

    void putSettings(String userId, JsonNode settings);
}
