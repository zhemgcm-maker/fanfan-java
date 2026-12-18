package org.example.fanfan.service.impl;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.ReentrantLock;

import org.example.fanfan.mapper.UserDataMapper;
import org.example.fanfan.service.UserDataService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class UserDataServiceImpl implements UserDataService {

    private static final String SETTINGS_CACHE_PREFIX =
            "fanfan:cache:settings:";
    private static final String PROFILE_CACHE_PREFIX =
            "fanfan:cache:profile:";
    // 合法的 JSON 不可能是这个裸字符串，用它代表“数据库里确认没有记录”。
    private static final String NULL_CACHE_VALUE =
            "__FANFAN_NULL__";

    private static final int LOCK_STRIPES = 64;

    private final UserDataMapper userDataMapper;
    private final ObjectMapper objectMapper;
    private final StringRedisTemplate redisTemplate;
    private final long settingsCacheTtlSeconds;
    private final long settingsNullCacheTtlSeconds;
    private final long profileCacheTtlSeconds;
    private final long profileNullCacheTtlSeconds;
    private final ReentrantLock[] cacheLocks;

    public UserDataServiceImpl(
            UserDataMapper userDataMapper,
            ObjectMapper objectMapper,
            StringRedisTemplate redisTemplate,
            @Value("${app.cache.settings-ttl-seconds:600}")
            long settingsCacheTtlSeconds,
            @Value("${app.cache.settings-null-ttl-seconds:60}")
            long settingsNullCacheTtlSeconds,
            @Value("${app.cache.profile-ttl-seconds:600}")
            long profileCacheTtlSeconds,
            @Value("${app.cache.profile-null-ttl-seconds:60}")
            long profileNullCacheTtlSeconds
    ) {
        this.userDataMapper = userDataMapper;
        this.objectMapper = objectMapper;
        this.redisTemplate = redisTemplate;
        this.settingsCacheTtlSeconds = settingsCacheTtlSeconds;
        this.settingsNullCacheTtlSeconds = settingsNullCacheTtlSeconds;
        this.profileCacheTtlSeconds = profileCacheTtlSeconds;
        this.profileNullCacheTtlSeconds = profileNullCacheTtlSeconds;
        this.cacheLocks = new ReentrantLock[LOCK_STRIPES];

        for (int i = 0; i < LOCK_STRIPES; i++) {
            this.cacheLocks[i] = new ReentrantLock();
        }
    }

    @Override
    public JsonNode getProfile(String userId) {
        String cacheKey = profileCacheKey(userId);

        CacheRead firstRead = readProfileCache(cacheKey);
        if (firstRead.hit()) {
            return firstRead.value();
        }

        ReentrantLock lock = profileLock(cacheKey);
        lock.lock();

        try {
            CacheRead secondRead = readProfileCache(cacheKey);
            if (secondRead.hit()) {
                return secondRead.value();
            }

            JsonNode profile = parseOrDefault(
                    userDataMapper.findProfile(userId)
            );

            if (profile == null) {
                writeProfileCache(
                        cacheKey,
                        NULL_CACHE_VALUE,
                        profileNullCacheTtlSeconds
                );
            } else {
                writeProfileCache(
                        cacheKey,
                        writeJson(profile),
                        profileCacheTtlSeconds
                );
            }
            return profile;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void putProfile(String userId, JsonNode profile) {
        putJson(userId, writeJson(profile), true);
        evictProfileCache(userId);
    }

    @Override
    public JsonNode getSettings(String userId) {
        String cacheKey = settingsCacheKey(userId);

        CacheRead firstRead = readSettingsCache(cacheKey);
        if (firstRead.hit()) {
            return firstRead.value();
        }

        ReentrantLock lock = settingsLock(cacheKey);
        lock.lock();

        try {
            // 拿到锁后再查一次，别的线程可能已经把结果写入缓存。
            CacheRead secondRead = readSettingsCache(cacheKey);
            if (secondRead.hit()) {
                return secondRead.value();
            }

            JsonNode settings = parseOrDefault(
                    userDataMapper.findSettings(userId)
            );

            if (settings == null) {
                writeSettingsCache(
                        cacheKey,
                        NULL_CACHE_VALUE,
                        settingsNullCacheTtlSeconds
                );
            } else {
                writeSettingsCache(
                        cacheKey,
                        writeJson(settings),
                        settingsCacheTtlSeconds
                );
            }
            return settings;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void putSettings(String userId, JsonNode settings) {
        putJson(userId, writeJson(settings), false);
        evictSettingsCache(userId);
    }

    private String settingsCacheKey(String userId) {
        return SETTINGS_CACHE_PREFIX + userId;
    }
    private String profileCacheKey(String userId) {
        return PROFILE_CACHE_PREFIX + userId;
    }

    private ReentrantLock settingsLock(String key) {
        int index = Math.floorMod(key.hashCode(), cacheLocks.length);
        return cacheLocks[index];
    }

    private ReentrantLock profileLock(String key) {
        int index = Math.floorMod(key.hashCode(), cacheLocks.length);
        return cacheLocks[index];
    }

    private CacheRead readSettingsCache(String cacheKey) {
        try {
            String cached = redisTemplate.opsForValue().get(cacheKey);

            if (cached == null || cached.isBlank()) {
                return CacheRead.miss();
            }

            if (NULL_CACHE_VALUE.equals(cached)) {
                return CacheRead.hitNull();
            }

            JsonNode value = parseCacheValue(cached);
            if (value == null) {
                redisTemplate.delete(cacheKey);
                return CacheRead.miss();
            }
            return CacheRead.hit(value);
        } catch (RuntimeException exception) {
            log.warn("读取 settings 缓存失败，回退 MySQL：{}",
                    exception.getMessage());
            return CacheRead.miss();
        }
    }
    private CacheRead readProfileCache(String cacheKey) {
        try {
            String cached = redisTemplate.opsForValue().get(cacheKey);
            if (cached == null || cached.isBlank()) {
                return CacheRead.miss();
            }
            if(NULL_CACHE_VALUE.equals(cached)) return CacheRead.hitNull();

            JsonNode value = parseCacheValue(cached);
            if (value == null) {
                redisTemplate.delete(cacheKey);
                return CacheRead.miss();
            }
            return CacheRead.hit(value);
        } catch (RuntimeException exception) {
            log.warn("读取 profile 缓存失败，回退 MySQL：{}",
                    exception.getMessage());
            return CacheRead.miss();
        }
    }

    private void writeSettingsCache(
            String cacheKey,
            String value,
            long baseTtlSeconds
    ) {
        try {
            redisTemplate.opsForValue().set(
                    cacheKey,
                    value,
                    ttlWithJitter(baseTtlSeconds)
            );
        } catch (RuntimeException exception) {
            log.warn("写入 settings 缓存失败：{}", exception.getMessage());
        }
    }

    private void writeProfileCache(
            String cacheKey,
            String value,
            long baseTtlSeconds
    ) {
        try {
            redisTemplate.opsForValue().set(
                    cacheKey,
                    value,
                    ttlWithJitter(baseTtlSeconds)
            );
        } catch (RuntimeException exception) {
            log.warn("写入 profile 缓存失败：{}", exception.getMessage());
        }
    }

    private Duration ttlWithJitter(long baseTtlSeconds) {
        long base = Math.max(1L, baseTtlSeconds);
        long jitterLimit = Math.max(1L, base / 5L);
        long jitter = ThreadLocalRandom.current()
                .nextLong(jitterLimit + 1L);
        return Duration.ofSeconds(base + jitter);
    }

    private void evictSettingsCache(String userId) {
        try {
            redisTemplate.delete(settingsCacheKey(userId));
        } catch (RuntimeException exception) {
            log.warn("删除 settings 缓存失败：{}", exception.getMessage());
        }
    }

    private void evictProfileCache(String userId) {
        try {
            redisTemplate.delete(profileCacheKey(userId));
        } catch (RuntimeException exception) {
            log.warn("删除 profile 缓存失败：{}", exception.getMessage());
        }
    }

    private void putJson(String userId, String data, boolean profile) {
        int updated = profile
                ? userDataMapper.updateProfile(userId, data)
                : userDataMapper.updateSettings(userId, data);

        if (updated == 1) {
            return;
        }

        try {
            if (profile) {
                userDataMapper.insertProfile(userId, data);
            } else {
                userDataMapper.insertSettings(userId, data);
            }
        } catch (DuplicateKeyException exception) {
            if (profile) {
                userDataMapper.updateProfile(userId, data);
            } else {
                userDataMapper.updateSettings(userId, data);
            }
        }
    }

    private String writeJson(JsonNode value) {
        try {
            return objectMapper.writeValueAsString(
                    value == null || value.isNull()
                            ? objectMapper.createObjectNode()
                            : value
            );
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("用户数据格式不正确", exception);
        }
    }

    private JsonNode parseOrDefault(String data) {
        if (data == null || data.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(data);
        } catch (JsonProcessingException exception) {
            return objectMapper.createObjectNode();
        }
    }

    private JsonNode parseCacheValue(String data) {
        try {
            return objectMapper.readTree(data);
        } catch (JsonProcessingException exception) {
            log.warn("Redis 中的用户数据缓存不是合法 JSON，将删除并回源 MySQL");
            return null;
        }
    }

    private record CacheRead(boolean hit, JsonNode value) {

        private static CacheRead miss() {
            return new CacheRead(false, null);
        }

        private static CacheRead hit(JsonNode value) {
            return new CacheRead(true, value);
        }

        private static CacheRead hitNull() {
            return new CacheRead(true, null);
        }
    }
}
