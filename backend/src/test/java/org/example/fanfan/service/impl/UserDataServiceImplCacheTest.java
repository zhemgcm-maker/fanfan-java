package org.example.fanfan.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.example.fanfan.mapper.UserDataMapper;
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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

class UserDataServiceImplCacheTest {

    private static LettuceConnectionFactory factory;
    private static StringRedisTemplate redis;
    private static boolean redisAvailable;

    private final List<String> keysToDelete = new ArrayList<>();
    private final ObjectMapper objectMapper = new ObjectMapper();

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
    void requireLocalRedis() {
        Assumptions.assumeTrue(
                redisAvailable,
                "本机 127.0.0.1:6379 Redis 未启动，跳过 Redis 集成测试"
        );
    }

    @AfterEach
    void cleanupKeys() {
        if (redis != null && !keysToDelete.isEmpty()) {
            redis.delete(keysToDelete);
        }
    }

    @Test
    void shouldCacheProfileAndEvictAfterUpdate() throws Exception {
        String userId = "profile-cache-test-" + UUID.randomUUID();
        String cacheKey = remember("fanfan:cache:profile:" + userId);
        UserDataMapper mapper = mock(UserDataMapper.class);

        when(mapper.findProfile(userId))
                .thenReturn("{\"allergies\":[\"花生\"],\"tastes\":[\"清淡\"]}");
        when(mapper.updateProfile(eq(userId), anyString())).thenReturn(1);

        UserDataServiceImpl service = service(mapper);

        JsonNode first = service.getProfile(userId);
        JsonNode second = service.getProfile(userId);

        assertNotNull(first);
        assertEquals("花生", first.path("allergies").path(0).asText());
        assertEquals(first, second);
        verify(mapper, times(1)).findProfile(userId);

        String cached = redis.opsForValue().get(cacheKey);
        assertNotNull(cached);
        assertTrue(cached.contains("花生"));
        Long ttl = redis.getExpire(cacheKey);
        assertNotNull(ttl);
        assertTrue(ttl > 0 && ttl <= 720);

        service.putProfile(
                userId,
                objectMapper.readTree("{\"allergies\":[],\"tastes\":[]}")
        );

        assertFalse(Boolean.TRUE.equals(redis.hasKey(cacheKey)));
        verify(mapper).updateProfile(eq(userId), anyString());
    }

    @Test
    void shouldCacheNullProfileBriefly() {
        String userId = "profile-null-test-" + UUID.randomUUID();
        String cacheKey = remember("fanfan:cache:profile:" + userId);
        UserDataMapper mapper = mock(UserDataMapper.class);

        when(mapper.findProfile(userId)).thenReturn(null);

        UserDataServiceImpl service = service(mapper);

        assertNull(service.getProfile(userId));
        assertNull(service.getProfile(userId));
        verify(mapper, times(1)).findProfile(userId);

        assertEquals("__FANFAN_NULL__", redis.opsForValue().get(cacheKey));
        Long ttl = redis.getExpire(cacheKey);
        assertNotNull(ttl);
        assertTrue(ttl > 0 && ttl <= 72);
    }

    private UserDataServiceImpl service(UserDataMapper mapper) {
        return new UserDataServiceImpl(
                mapper,
                objectMapper,
                redis,
                600,
                60,
                600,
                60
        );
    }

    private String remember(String key) {
        keysToDelete.add(key);
        redis.delete(key);
        return key;
    }
}
