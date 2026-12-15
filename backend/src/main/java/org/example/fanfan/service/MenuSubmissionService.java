package org.example.fanfan.service;

import java.util.List;
import java.util.Map;

import org.example.fanfan.pojo.LoginUser;

import com.fasterxml.jackson.databind.JsonNode;

public interface MenuSubmissionService {

    Map<String, Object> submit(LoginUser user, JsonNode body);

    Map<String, Object> mine(String userId);

    Map<String, Object> pendingSummary(int limit);

    Map<String, Object> pendingExport(int limit);

    int review(List<String> ids, String status, String note);
}
