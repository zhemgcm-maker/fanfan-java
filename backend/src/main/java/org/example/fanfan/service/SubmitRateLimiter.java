package org.example.fanfan.service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class SubmitRateLimiter {

    private static final String KEY_PREFIX =
            "fanfan:rate:submit:";

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<Long> script;
    private final int perMinute;

    // 只有 Redis 不可用时才使用这个本地降级 Map
    private final ConcurrentHashMap<String, Deque<Long>> localHits =
            new ConcurrentHashMap<>();

    public SubmitRateLimiter(
            StringRedisTemplate redisTemplate,
            @Value("${app.submit.per-minute:2}") int perMinute
    ) {
        this.redisTemplate = redisTemplate;
        this.perMinute = Math.max(1, perMinute);
        // 加载 Lua 脚本

        this.script = new DefaultRedisScript<>();
        this.script.setLocation(
                new ClassPathResource(
                        "redis/scripts/submit_rate_limit.lua"
                )
        );
        this.script.setResultType(Long.class);
    }

    public boolean allow(String userId) {
        long now = System.currentTimeMillis();

        try {
            String member = now + ":" + UUID.randomUUID();

            Long result = redisTemplate.execute(
                    script,
                    List.of(KEY_PREFIX + userId),
                    String.valueOf(now),
                    "60000",
                    String.valueOf(perMinute),
                    member
            );

            if (result != null) {
                return result == 1L;
            }
        } catch (RuntimeException exception) {
            log.warn("Redis 限流不可用，回退本地限流：{}",
                    exception.getMessage());
        }

        return allowLocally(userId, now);
    }

    private boolean allowLocally(String userId, long now) {
        Deque<Long> hits = localHits.computeIfAbsent(
                userId,
                ignored -> new ArrayDeque<>()
        );

        synchronized (hits) {
            while (!hits.isEmpty()
                    && now - hits.peekFirst() >= 60_000L) {
                hits.removeFirst();
            }

            if (hits.size() >= perMinute) {
                return false;
            }

            hits.addLast(now);

            if (localHits.size() > 5_000) {
                localHits.clear();
            }
            return true;
        }
    }
}