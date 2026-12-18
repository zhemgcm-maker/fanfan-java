package org.example.fanfan.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

class SubmitRateLimiterTest {

    private static LettuceConnectionFactory factory;
    private static StringRedisTemplate redis;
    private static boolean redisAvailable;

    private String userId;
    private String key;

    @BeforeAll
    static void connectRedis() {
        try {
            factory = new LettuceConnectionFactory(
                    new RedisStandaloneConfiguration("127.0.0.1", 6379)
            );
            factory.afterPropertiesSet();
            redis = new StringRedisTemplate(factory);
            redis.afterPropertiesSet();
            try (RedisConnection connection = factory.getConnection()) {
                redisAvailable = "PONG".equals(connection.ping());
            }
        } catch (Exception exception) {
            redisAvailable = false;
        }
    }

    @AfterAll
    static void closeRedis() {
        if (factory != null) {
            factory.destroy();
        }
    }

    @BeforeEach
    void prepare() {
        Assumptions.assumeTrue(
                redisAvailable,
                "本机 127.0.0.1:6379 Redis 未启动，跳过限流集成测试"
        );
        userId = "rate-test-" + UUID.randomUUID();
        key = "fanfan:rate:submit:" + userId;
        redis.delete(key);
    }

    @AfterEach
    void cleanup() {
        if (redis != null && key != null) {
            redis.delete(key);
        }
    }

    @Test
    void shouldAllowTwoSubmissionsWithinOneMinuteAndRejectThird() {
        SubmitRateLimiter limiter = new SubmitRateLimiter(redis, 2);

        assertTrue(limiter.allow(userId));
        assertTrue(limiter.allow(userId));
        assertFalse(limiter.allow(userId));

        Long cardinality = redis.opsForZSet().zCard(key);
        assertNotNull(cardinality);
        assertEquals(2L, cardinality);

        Long ttl = redis.getExpire(key);
        assertNotNull(ttl);
        assertTrue(ttl > 0 && ttl <= 70);
    }

    @Test
    void shouldShareWindowBetweenTwoLimiterInstances() {
        SubmitRateLimiter instanceA = new SubmitRateLimiter(redis, 2);
        SubmitRateLimiter instanceB = new SubmitRateLimiter(redis, 2);

        // 模拟两个后端实例收到同一用户的三次快速提交。
        assertTrue(instanceA.allow(userId));
        assertTrue(instanceB.allow(userId));
        assertFalse(instanceA.allow(userId));
        assertFalse(instanceB.allow(userId));
    }
}
