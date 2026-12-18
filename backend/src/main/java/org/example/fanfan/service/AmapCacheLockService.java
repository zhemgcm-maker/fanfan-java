package org.example.fanfan.service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class AmapCacheLockService {

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<Long> unlockScript;

    public AmapCacheLockService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.unlockScript = new DefaultRedisScript<>();
        this.unlockScript.setLocation(
                new ClassPathResource("redis/scripts/unlock_amap.lua")
        );
        this.unlockScript.setResultType(Long.class);
    }

    /**
     * 成功返回本次锁的 token，失败返回 null。
     * Redis 连接异常会继续抛出，让调用方决定如何降级。
     */
    public String tryLock(String lockKey, Duration ttl) {
        String token = UUID.randomUUID().toString();
        Boolean acquired = redisTemplate.opsForValue()
                .setIfAbsent(lockKey, token, ttl);
        return Boolean.TRUE.equals(acquired) ? token : null;
    }

    public void unlock(String lockKey, String token) {
        if (lockKey == null || token == null || token.isBlank()) {
            return;
        }
        try {
            redisTemplate.execute(
                    unlockScript,
                    List.of(lockKey),
                    token
            );
        } catch (RuntimeException exception) {
            log.warn(
                    "释放高德缓存锁失败，将等待自动过期：{}",
                    exception.getMessage()
            );
        }
    }
}
