package org.example.fanfan.interceptor;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.example.fanfan.common.RequestAttributeConstants;
import org.example.fanfan.pojo.LoginUser;
import org.example.fanfan.util.Jwts;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class JwtAuthInterceptor implements HandlerInterceptor {

    private final Jwts jwts;
    private final ObjectMapper objectMapper;

    public JwtAuthInterceptor(Jwts jwts, ObjectMapper objectMapper) {
        this.jwts = jwts;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler
    ) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            writeUnauthorized(response, "未登录");
            return false;
        }

        String token = authorization.substring(7).trim();
        if (token.isEmpty()) {
            writeUnauthorized(response, "未登录");
            return false;
        }

        try {
            LoginUser user = jwts.parseLoginUser(token);
            request.setAttribute(RequestAttributeConstants.LOGIN_USER, user);
            return true;
        } catch (JwtException | IllegalArgumentException exception) {
            writeUnauthorized(response, "登录已过期，请重新登录");
            return false;
        }
    }

    private void writeUnauthorized(
            HttpServletResponse response,
            String message
    ) throws Exception {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Map.of("error", message));
    }
}
