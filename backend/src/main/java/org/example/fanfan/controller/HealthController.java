package org.example.fanfan.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class HealthController {

    private final String databaseKind;

    public HealthController(
            @Value("${spring.datasource.driver-class-name}") String driverClassName
    ) {
        this.databaseKind = driverClassName.contains("postgres")
                ? "postgres"
                : driverClassName.contains("mysql") ? "mysql"
                : driverClassName.contains("h2") ? "h2" : driverClassName;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("ok", true);
        response.put("name", "今天吃啥·后端");
        response.put("db", databaseKind);
        response.put("time", System.currentTimeMillis());
        return response;
    }
}
