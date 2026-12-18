package org.example.fanfan.service;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import org.example.fanfan.cache.AmapCacheKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class AmapCacheService {

    // 高德连接 8 秒 + 读取 20 秒；锁 TTL 留到 35 秒，避免回源未结束时锁先过期。
    private static final long INFLIGHT_WAIT_TIMEOUT_MILLIS = 70_000L;
    private static final long LOCK_TTL_MILLIS = 35_000L;
    private static final long LOCK_WAIT_MILLIS = 35_000L;
    private static final long LOCK_POLL_INTERVAL_MILLIS = 50L;

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final AmapCacheLockService lockService;
    private final boolean enabled;
    private final long geoTtlSeconds;
    private final long aroundTtlSeconds;

    // Caffeine 是本机进程内的缓存，不需要网络。
    private final Cache<String, JsonNode> localCache;

    // 同一个 Key 同时只允许一个线程回源，其余线程等待并复用结果。
    private final ConcurrentHashMap<String, CompletableFuture<JsonNode>> inflight =
            new ConcurrentHashMap<>();

    public AmapCacheService(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            AmapCacheLockService lockService,
            @Value("${app.cache.amap.enabled:true}") boolean enabled,
            @Value("${app.cache.amap.geo-ttl-seconds:604800}")
            long geoTtlSeconds,
            @Value("${app.cache.amap.around-ttl-seconds:1200}")
            long aroundTtlSeconds,
            @Value("${app.cache.amap.l1-ttl-seconds:600}")
            long l1TtlSeconds,
            @Value("${app.cache.amap.l1-max-size:2000}")
            long l1MaxSize
    ) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.lockService = lockService;
        this.enabled = enabled;
        this.geoTtlSeconds = Math.max(1L, geoTtlSeconds);
        this.aroundTtlSeconds = Math.max(1L, aroundTtlSeconds);

        // 本地缓存不能比 Redis 活得更久，也不能小于 1 秒。
        long effectiveL1Ttl = Math.max(
                1L,
                Math.min(
                        l1TtlSeconds,
                        Math.min(this.geoTtlSeconds, this.aroundTtlSeconds)
                )
        );
        long effectiveL1MaxSize = Math.max(1L, l1MaxSize);

        this.localCache = Caffeine.newBuilder()
                .maximumSize(effectiveL1MaxSize)
                .expireAfterWrite(Duration.ofSeconds(effectiveL1Ttl))
                .build();
    }

    /**
     * 按 L1 -> Redis -> loader 的顺序获取数据。
     *
     * loader 就是“真正去请求高德”的方法。
     */
    public JsonNode get(
            String path,
            JsonNode params,
            Supplier<JsonNode> loader
    ) {
        Optional<AmapCacheKey.Keys> optionalKeys =
                AmapCacheKey.keys(path, params);

        // 不在白名单、没有生成 Key，或者缓存关闭时，直接请求高德。
        if (!enabled || optionalKeys.isEmpty()) {
            return loader.get();
        }

        AmapCacheKey.Keys keys = optionalKeys.get();
        String cacheKey = keys.cacheKey();

        // 1. 先查本机 Caffeine。
        JsonNode localValue = localCache.getIfPresent(cacheKey);
        if (localValue != null) {
            return localValue;
        }

        // 2. 每个 Key 一个 Future，只有第一个线程能成为回源者。
        CompletableFuture<JsonNode> mine = new CompletableFuture<>();
        CompletableFuture<JsonNode> running =
                inflight.putIfAbsent(cacheKey, mine);

        if (running != null) {
            return await(running, loader);
        }

        try {
            // 3. 拿到回源资格后再检查一次 Caffeine。
            JsonNode afterLock = localCache.getIfPresent(cacheKey);
            if (afterLock != null) {
                mine.complete(afterLock);
                return afterLock;
            }

            // 4. 再查 Redis。Redis 不可用时只保留本机缓存并直接回源。
            RedisLookup redisLookup = lookupRedis(cacheKey);
            if (redisLookup.value() != null) {
                mine.complete(redisLookup.value());
                return redisLookup.value();
            }
            if (!redisLookup.available()) {
                return loadAndCache(
                        cacheKey,
                        path,
                        loader,
                        mine,
                        false
                );
            }

            // 5. 多个后端实例之间，每个缓存 Key 只允许一个实例回源。
            return loadWithDistributedLock(keys, path, loader, mine);
        } catch (RuntimeException | Error exception) {
            // 回源失败也要唤醒等待者。
            mine.completeExceptionally(exception);
            throw exception;
        } finally {
            // 完成或失败之后都必须移除。
            inflight.remove(cacheKey, mine);
        }
    }

    private JsonNode loadWithDistributedLock(
            AmapCacheKey.Keys keys,
            String path,
            Supplier<JsonNode> loader,
            CompletableFuture<JsonNode> mine
    ) {
        String cacheKey = keys.cacheKey();
        String lockKey = keys.lockKey();
        long deadline = System.nanoTime()
                + TimeUnit.MILLISECONDS.toNanos(LOCK_WAIT_MILLIS);

        while (true) {
            String lockToken;
            try {
                lockToken = lockService.tryLock(
                        lockKey,
                        Duration.ofMillis(LOCK_TTL_MILLIS)
                );
            } catch (RuntimeException exception) {
                log.warn(
                        "高德缓存分布式锁不可用，降级为本机直接回源：{}",
                        exception.getMessage()
                );
                return loadAndCache(cacheKey, path, loader, mine, false);
            }

            if (lockToken != null) {
                try {
                    // 拿到锁后再查一次：前一个实例可能刚写完 Redis 并释放锁。
                    RedisLookup afterLock = lookupRedis(cacheKey);
                    if (afterLock.value() != null) {
                        mine.complete(afterLock.value());
                        return afterLock.value();
                    }
                    return loadAndCache(
                            cacheKey,
                            path,
                            loader,
                            mine,
                            afterLock.available()
                    );
                } finally {
                    lockService.unlock(lockKey, lockToken);
                }
            }

            if (System.nanoTime() >= deadline) {
                log.warn("等待高德缓存分布式锁超时，降级为自行回源");
                return loadAndCache(cacheKey, path, loader, mine, true);
            }

            sleepBeforePolling();

            // 没抢到锁的实例等前一个实例把结果写进 Redis。
            RedisLookup polled = lookupRedis(cacheKey);
            if (polled.value() != null) {
                mine.complete(polled.value());
                return polled.value();
            }
            if (!polled.available()) {
                return loadAndCache(cacheKey, path, loader, mine, false);
            }
        }
    }

    private JsonNode loadAndCache(
            String cacheKey,
            String path,
            Supplier<JsonNode> loader,
            CompletableFuture<JsonNode> mine,
            boolean redisReadable
    ) {
        JsonNode freshValue = loader.get();

        if (!isSuccess(freshValue)) {
            mine.complete(freshValue);
            return freshValue;
        }

        localCache.put(cacheKey, freshValue);
        mine.complete(freshValue);

        if (redisReadable) {
            writeRedis(cacheKey, path, freshValue);
        }
        return freshValue;
    }

    private RedisLookup lookupRedis(String cacheKey) {
        try {
            String cachedJson = redisTemplate.opsForValue().get(cacheKey);
            if (cachedJson == null) {
                return new RedisLookup(null, true);
            }

            try {
                JsonNode redisValue = objectMapper.readTree(cachedJson);
                localCache.put(cacheKey, redisValue);
                return new RedisLookup(redisValue, true);
            } catch (Exception parseException) {
                log.warn("高德缓存内容无法解析，删除该 Key：{}", cacheKey);
                redisTemplate.delete(cacheKey);
                return new RedisLookup(null, true);
            }
        } catch (RuntimeException exception) {
            log.warn(
                    "高德缓存 Redis 读取失败，降级为直连高德：{}",
                    exception.getMessage()
            );
            return new RedisLookup(null, false);
        }
    }

    private void sleepBeforePolling() {
        try {
            Thread.sleep(LOCK_POLL_INTERVAL_MILLIS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                    "等待高德缓存分布式锁时被中断",
                    exception
            );
        }
    }

    private JsonNode await(
            CompletableFuture<JsonNode> running,
            Supplier<JsonNode> loader
    ) {
        try {
            return running.get(
                    INFLIGHT_WAIT_TIMEOUT_MILLIS,
                    TimeUnit.MILLISECONDS
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待高德缓存结果时被中断", exception);
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("高德缓存回源失败", cause);
        } catch (TimeoutException exception) {
            log.warn("等待同一个高德缓存 Key 超时，降级为自行请求");
            return loader.get();
        }
    }

    private boolean isSuccess(JsonNode response) {
        return response != null
                && "1".equals(response.path("status").asText(""));
    }

    private void writeRedis(
            String cacheKey,
            String path,
            JsonNode value
    ) {
        try {
            String json = objectMapper.writeValueAsString(value);
            long ttlSeconds = "/geocode/geo".equals(path)
                    ? geoTtlSeconds
                    : aroundTtlSeconds;

            redisTemplate.opsForValue().set(
                    cacheKey,
                    json,
                    Duration.ofSeconds(ttlSeconds)
            );
        } catch (Exception exception) {
            // 缓存写失败不能影响业务返回。
            log.warn(
                    "高德缓存 Redis 写入失败，本次忽略：{}",
                    exception.getMessage()
            );
        }
    }

    private record RedisLookup(JsonNode value, boolean available) {
    }
}
