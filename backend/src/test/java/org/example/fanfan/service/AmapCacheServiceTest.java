package org.example.fanfan.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.example.fanfan.cache.AmapCacheKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

@ExtendWith(MockitoExtension.class)
class AmapCacheServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    @Mock
    private AmapCacheLockService lockService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AmapCacheService cacheService;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(lockService.tryLock(anyString(), any(Duration.class)))
                .thenReturn("test-lock-token");
        cacheService = new AmapCacheService(
                redisTemplate,
                objectMapper,
                lockService,
                true,
                604800L,
                1200L,
                600L,
                100L
        );
    }

    @Test
    void shouldCoalesceConcurrentRequestsForSameKey() throws Exception {
        ObjectNode params = aroundParams("川菜");
        JsonNode response = objectMapper.readTree("""
                {"status":"1","pois":[{"id":"B001"}]}
                """);
        when(valueOps.get(anyString())).thenReturn(null);

        AtomicInteger loaderCalls = new AtomicInteger();
        CountDownLatch leaderEntered = new CountDownLatch(1);
        CountDownLatch releaseLeader = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        Supplier<JsonNode> loader = () -> {
            loaderCalls.incrementAndGet();
            leaderEntered.countDown();
            awaitLatch(releaseLeader);
            return response;
        };

        try {
            Future<JsonNode> first = pool.submit(
                    () -> cacheService.get("/place/around", params, loader)
            );
            assertTrue(leaderEntered.await(2, TimeUnit.SECONDS));

            Future<JsonNode> second = pool.submit(
                    () -> cacheService.get("/place/around", params, loader)
            );
            waitUntilPoolHasActiveThreads(pool, 2);
            Thread.sleep(50L);

            assertFalse(second.isDone());
            assertEquals(1, loaderCalls.get());

            releaseLeader.countDown();
            assertSame(response, first.get(2, TimeUnit.SECONDS));
            assertSame(response, second.get(2, TimeUnit.SECONDS));
            assertEquals(1, loaderCalls.get());
        } finally {
            releaseLeader.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void shouldAllowDifferentKeysToLoadInParallel() throws Exception {
        ObjectNode firstParams = aroundParams("川菜");
        ObjectNode secondParams = aroundParams("火锅");
        JsonNode response = objectMapper.readTree("""
                {"status":"1","pois":[]}
                """);
        when(valueOps.get(anyString())).thenReturn(null);

        AtomicInteger loaderCalls = new AtomicInteger();
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch secondEntered = new CountDownLatch(1);
        CountDownLatch releaseAll = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        Supplier<JsonNode> firstLoader = () -> {
            loaderCalls.incrementAndGet();
            firstEntered.countDown();
            awaitLatch(releaseAll);
            return response;
        };
        Supplier<JsonNode> secondLoader = () -> {
            loaderCalls.incrementAndGet();
            secondEntered.countDown();
            awaitLatch(releaseAll);
            return response;
        };

        try {
            Future<JsonNode> first = pool.submit(
                    () -> cacheService.get("/place/around", firstParams, firstLoader)
            );
            Future<JsonNode> second = pool.submit(
                    () -> cacheService.get("/place/around", secondParams, secondLoader)
            );

            assertTrue(firstEntered.await(2, TimeUnit.SECONDS));
            assertTrue(secondEntered.await(2, TimeUnit.SECONDS));
            assertEquals(2, loaderCalls.get());

            releaseAll.countDown();
            assertSame(response, first.get(2, TimeUnit.SECONDS));
            assertSame(response, second.get(2, TimeUnit.SECONDS));
        } finally {
            releaseAll.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void shouldRemoveInflightEntryWhenLoaderFails() throws Exception {
        ObjectNode params = aroundParams("川菜");
        when(valueOps.get(anyString())).thenReturn(null);

        assertThrows(
                IllegalStateException.class,
                () -> cacheService.get("/place/around", params, () -> {
                    throw new IllegalStateException("高德暂时不可用");
                })
        );

        JsonNode retryResponse = objectMapper.readTree("""
                {"status":"1","pois":[{"id":"B002"}]}
                """);
        AtomicInteger retryCalls = new AtomicInteger();
        JsonNode actual = cacheService.get(
                "/place/around",
                params,
                () -> {
                    retryCalls.incrementAndGet();
                    return retryResponse;
                }
        );

        assertSame(retryResponse, actual);
        assertEquals(1, retryCalls.get());
    }

    private ObjectNode aroundParams(String keyword) {
        ObjectNode params = objectMapper.createObjectNode();
        params.put("location", "115.48,38.86");
        params.put("keywords", keyword);
        params.put("radius", 4200);
        params.put("offset", 12);
        params.put("page", 1);
        params.put("extensions", "all");
        params.put("sortrule", "distance");
        assertTrue(AmapCacheKey.of("/place/around", params).isPresent());
        return params;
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

    private void waitUntilPoolHasActiveThreads(
            ExecutorService pool,
            int expected
    ) throws InterruptedException {
        ThreadPoolExecutor executor = (ThreadPoolExecutor) pool;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (executor.getActiveCount() < expected
                && System.nanoTime() < deadline) {
            Thread.sleep(10L);
        }
        assertEquals(expected, executor.getActiveCount());
    }
}
