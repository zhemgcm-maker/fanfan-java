package org.example.fanfan.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.example.fanfan.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class SubmitAdminGuard {

    private final String adminKey;

    public SubmitAdminGuard(@Value("${app.submit.admin-key:}") String adminKey) {
        this.adminKey = adminKey == null ? "" : adminKey;
    }

    public void requireValidKey(String given) {
        if (adminKey.isBlank()) {
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "还没配 SUBMIT_ADMIN_KEY：去函数计算「函数配置 → 环境变量」加一个随机字符串"
            );
        }

        byte[] expected = adminKey.getBytes(StandardCharsets.UTF_8);
        byte[] actual = String.valueOf(given == null ? "" : given)
                .getBytes(StandardCharsets.UTF_8);
        if (expected.length != actual.length
                || !MessageDigest.isEqual(expected, actual)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Not Found");
        }
    }
}
