package org.example.fanfan.controller;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.example.fanfan.common.ApiException;
import org.example.fanfan.common.RequestAttributeConstants;
import org.example.fanfan.pojo.LoginUser;
import org.example.fanfan.service.MenuSubmissionService;
import org.example.fanfan.service.SubmitAdminGuard;
import org.example.fanfan.service.SubmitLockService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/submit")
public class MenuSubmissionController {

    private final MenuSubmissionService submissionService;
    private final SubmitAdminGuard adminGuard;
    private final String databaseKind;
    private final SubmitLockService lockService;

    public MenuSubmissionController(
            MenuSubmissionService submissionService,
            SubmitAdminGuard adminGuard,
            SubmitLockService lockService,
            @Value("${spring.datasource.driver-class-name}") String driverClassName

    ) {
        this.submissionService = submissionService;
        this.adminGuard = adminGuard;
        this.lockService = lockService;
        this.databaseKind = driverClassName.contains("postgres")
                ? "postgres"
                : driverClassName.contains("mysql") ? "mysql"
                : driverClassName.contains("h2") ? "h2" : driverClassName;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("ok", true);
        response.put("db", databaseKind);
        response.put("dailyMax", submissionService instanceof org.example.fanfan.service.impl.MenuSubmissionServiceImpl impl
                ? impl.configDailyMax() : 5);
        response.put("perMinute", submissionService instanceof org.example.fanfan.service.impl.MenuSubmissionServiceImpl impl
                ? impl.configPerMinute() : 2);
        response.put("maxImages", submissionService instanceof org.example.fanfan.service.impl.MenuSubmissionServiceImpl impl
                ? impl.configMaxImages() : 5);
        response.put("time", System.currentTimeMillis());
        return response;
    }

    @PostMapping
    public Map<String, Object> submit(
            @RequestAttribute(RequestAttributeConstants.LOGIN_USER) LoginUser user,
            @RequestBody JsonNode body
    ) {
        String token = lockService.tryLock(user.id());
        if (token == null) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "上一份菜单还在提交中，请稍后再试"
            );
        }
        try {
            return submissionService.submit(user, body);
        } finally {
            lockService.unlock(user.id(), token);
        }
    }

    @GetMapping("/mine")
    public Map<String, Object> mine(
            @RequestAttribute(RequestAttributeConstants.LOGIN_USER) LoginUser user
    ) {
        return submissionService.mine(user.id());
    }

    @GetMapping("/pending")
    public ResponseEntity<?> pending(
            @RequestParam(name = "key", required = false) String key,
            @RequestParam(name = "list", required = false) String list,
            @RequestParam(name = "limit", defaultValue = "10") int limit
    ) {
        adminGuard.requireValidKey(key);
        if ("1".equals(list)) {
            return ResponseEntity.ok(submissionService.pendingSummary(limit));
        }

        Map<String, Object> body = submissionService.pendingExport(limit);
        String day = LocalDate.now().toString();
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename("fanfan-pending-" + day + ".json", StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(body);
    }

    @PostMapping("/review")
    public Map<String, Object> review(@RequestBody JsonNode body) {
        adminGuard.requireValidKey(body.path("key").asText(""));

        String status = body.path("status").asText("");
        List<String> ids = new ArrayList<>();
        if (body.path("ids").isArray()) {
            body.path("ids").forEach(node -> ids.add(node.asText("")));
        }
        String note = body.path("note").asText("");

        int updated = submissionService.review(ids, status, note);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("ok", true);
        response.put("updated", updated);
        response.put("status", status);
        return response;
    }
}
