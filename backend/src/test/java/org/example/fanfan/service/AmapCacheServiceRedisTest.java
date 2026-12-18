package org.example.fanfan.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.example.fanfan.cache.AmapCacheKey;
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
import com.fasterxml.jackson.databind.node.ObjectNode;

class AmapCacheServiceRedisTest {

    private static LettuceConnectionFactory factory;
    private static StringRedisTemplate redis;
    private static boolean redisAvailable;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ObjectNode params;
    private AmapCacheKey.Keys keys;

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
                "本机 127.0.0.1:6379 Redis 未启动，跳过跨实例缓存集成测试"
        );
        params = objectMapper.createObjectNode();
        params.put("location", "115.48,38.86");
        params.put("keywords", "跨实例测试");
        params.put("radius", 4200);
        params.put("offset", 12);
        params.put("page", 1);
        params.put("extensions", "all");
        params.put("sortrule", "distance");
        keys = AmapCacheKey.keys("/place/around", params).orElseThrow();
        redis.delete(keys.cacheKey());
        redis.delete(keys.lockKey());
    }

    @AfterEach
    void cleanup() {
        if (redis != null && keys != null) {
            redis.delete(keys.cacheKey());
            redis.delete(keys.lockKey());
        }
    }

    @Test
    void shouldLoadOnlyOnceWhenTwoInstancesMissTheSameKeyTogether()
            throws Exception {
        AmapCacheService instanceA = newService();
        AmapCacheService instanceB = newService();
        JsonNode response = objectMapper.readTree("""
                {"status":"1","pois":[{"id":"B001","name":"跨实例测试店"}]}
                """);
        AtomicInteger upstreamCalls = new AtomicInteger();
        CountDownLatch leaderEntered = new CountDownLatch(1);
        CountDownLatch releaseLeader = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        Supplier<JsonNode> leaderLoader = () -> {
            upstreamCalls.incrementAndGet();
            leaderEntered.countDown();
            awaitLatch(releaseLeader);
            return response;
        };
        Supplier<JsonNode> followerLoader = () -> {
            upstreamCalls.incrementAndGet();
            return response;
        };

        try {
            Future<JsonNode> first = pool.submit(
                    () -> instanceA.get("/place/around", params, leaderLoader)
            );
            assertTrue(leaderEntered.await(2, TimeUnit.SECONDS));
            assertNotNull(redis.opsForValue().get(keys.lockKey()));

            Future<JsonNode> second = pool.submit(
                    () -> instanceB.get("/place/around", params, followerLoader)
            );
            Thread.sleep(200L);

            assertFalse(second.isDone());
            assertEquals(1, upstreamCalls.get());

            releaseLeader.countDown();
            assertEquals(response, first.get(5, TimeUnit.SECONDS));
            assertEquals(response, second.get(5, TimeUnit.SECONDS));
            assertEquals(1, upstreamCalls.get());
            assertNull(redis.opsForValue().get(keys.lockKey()));
        } finally {
            releaseLeader.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void wrongOwnerCannotReleaseAmapCacheLock() {
        AmapCacheLockService lockA = new AmapCacheLockService(redis);
        AmapCacheLockService lockB = new AmapCacheLockService(redis);

        String token = lockA.tryLock(keys.lockKey(), Duration.ofSeconds(5));
        assertNotNull(token);
        assertNull(lockB.tryLock(keys.lockKey(), Duration.ofSeconds(5)));

        lockB.unlock(keys.lockKey(), "wrong-token");
        assertNotNull(redis.opsForValue().get(keys.lockKey()));

        lockA.unlock(keys.lockKey(), token);
        assertNull(redis.opsForValue().get(keys.lockKey()));
    }

    private AmapCacheService newService() {
        return new AmapCacheService(
                redis,
                objectMapper,
                new AmapCacheLockService(redis),
                true,
                604800L,
                1200L,
                600L,
                100L
        );
    }

    private void awaitLatch(CountDownLatch latch) {
        try {
            if (!latch.await(2, TimeUnit.SECONDS)) {
                throw new IllegalStateException("等待测试闸门超时");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("测试线程被中断", exception);
        }
    }
}
