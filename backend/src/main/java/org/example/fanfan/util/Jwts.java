package org.example.fanfan.util;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import javax.crypto.SecretKey;

import org.example.fanfan.pojo.LoginUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.security.Keys;

@Component
public class Jwts {

    private final SecretKey secretKey;
    private final long expireSeconds;
    private final io.jsonwebtoken.JwtParser parser;

    public Jwts(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expire-seconds}") long expireSeconds
    ) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET 必须至少包含 32 个字节");
        }
        this.secretKey = Keys.hmacShaKeyFor(keyBytes);
        this.expireSeconds = expireSeconds;
        this.parser = io.jsonwebtoken.Jwts.parser()
                .verifyWith(secretKey)
                .build();
    }

    public String issueToken(LoginUser user) {
        Instant now = Instant.now();
        return io.jsonwebtoken.Jwts.builder()
                .subject(user.username())
                .claim("id", user.id())
                .claim("username", user.username())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(expireSeconds)))
                .signWith(secretKey)
                .compact();
    }

    public LoginUser parseLoginUser(String token) {
        Claims claims = parser.parseSignedClaims(token).getPayload();
        String id = claims.get("id", String.class);
        String username = claims.get("username", String.class);
        if (id == null || username == null) {
            throw new JwtException("JWT 缺少必要身份信息");
        }
        return new LoginUser(id, username);
    }
}
