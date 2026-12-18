package org.example.fanfan.service;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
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

class SubmitLockServiceTest {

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
                "本机 127.0.0.1:6379 Redis 未启动，跳过分布式锁集成测试"
        );
        userId = "lock-test-" + UUID.randomUUID();
        key = "fanfan:lock:submit:" + userId;
        redis.delete(key);
    }

    @AfterEach
    void cleanup() {
        if (redis != null && key != null) {
            redis.delete(key);
        }
    }

    @Test
    void shouldRejectConcurrentLockAndReleaseOwnedToken() {
        SubmitLockService service = new SubmitLockService(redis, 10_000L);

        String first = service.tryLock(userId);
        assertNotNull(first);
        assertTrue(first.startsWith("redis:"));

        assertNull(service.tryLock(userId));

        String storedToken = redis.opsForValue().get(key);
        assertNotNull(storedToken);
        assertEquals(first.substring("redis:".length()), storedToken);

        Long ttl = redis.getExpire(key);
        assertNotNull(ttl);
        assertTrue(ttl > 0 && ttl <= 10L);

        service.unlock(userId, first);
        assertNull(redis.opsForValue().get(key));

        String second = service.tryLock(userId);
        assertNotNull(second);
        service.unlock(userId, second);
        assertNull(redis.opsForValue().get(key));
    }

    @Test
    void shouldShareLockBetweenTwoInstancesAndRejectWrongToken() {
        SubmitLockService instanceA = new SubmitLockService(redis, 10_000L);
        SubmitLockService instanceB = new SubmitLockService(redis, 10_000L);

        String handleA = instanceA.tryLock(userId);
        assertNotNull(handleA);

        // 模拟两个后端实例收到同一用户的两个并发提交。
        assertNull(instanceB.tryLock(userId));

        // 另一个持有者不能拿错误 token 提前删掉 A 的锁。
        instanceB.unlock(userId, "redis:wrong-token");
        assertNotNull(redis.opsForValue().get(key));

        // A 正常释放后，B 才能获得锁。
        instanceA.unlock(userId, handleA);
        String handleB = instanceB.tryLock(userId);
        assertNotNull(handleB);
        instanceB.unlock(userId, handleB);
        assertNull(redis.opsForValue().get(key));
    }
}
