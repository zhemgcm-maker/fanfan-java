package org.example.fanfan.service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class SubmitLockService {

    private static final String KEY_PREFIX =
            "fanfan:lock:submit:";

    private static final int LOCAL_STRIPES = 64;

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<Long> unlockScript;
    private final long lockTtlMillis;
    private final ReentrantLock[] localLocks;

    public SubmitLockService(
            StringRedisTemplate redisTemplate,
            @Value("${app.submit.lock-ttl-millis:10000}")
            long lockTtlMillis
    ) {
        this.redisTemplate = redisTemplate;
        this.lockTtlMillis = Math.max(1000L, lockTtlMillis);

        // 加载释放锁的 Lua 脚本
        //
        this.unlockScript = new DefaultRedisScript<>();
        this.unlockScript.setLocation(
                new ClassPathResource(
                        "redis/scripts/unlock_submit.lua"
                )
        );
        this.unlockScript.setResultType(Long.class);


        // 初始化本地锁数组
        this.localLocks = new ReentrantLock[LOCAL_STRIPES];
        for (int i = 0; i < LOCAL_STRIPES; i++) {
            localLocks[i] = new ReentrantLock();
        }
    }

    /**
     * 成功返回锁凭证；失败返回 null。
     */
    public String tryLock(String userId) {
        String token = UUID.randomUUID().toString();

        try {
            //SET fanfan:lock:submit:{userId} token NX PX 10000
            Boolean ok = redisTemplate.opsForValue().setIfAbsent(
                    KEY_PREFIX + userId,
                    token,
                    Duration.ofMillis(lockTtlMillis)
            );

            if (Boolean.TRUE.equals(ok)) {
                return "redis:" + token;
            }
            if (Boolean.FALSE.equals(ok)) {
                return null;
            }
        } catch (RuntimeException exception) {
            log.warn("Redis 分布式锁不可用，回退本地锁：{}",
                    exception.getMessage());
        }

        ReentrantLock localLock = localLock(userId);
        if (localLock.tryLock()) {
            return "local:" + token;
        }
        return null;
    }

    public void unlock(String userId, String handle) {
        if (handle == null || handle.isBlank()) {
            return;
        }

        if (handle.startsWith("redis:")) {
            String token = handle.substring("redis:".length());
            try {
                redisTemplate.execute(
                        unlockScript,
                        List.of(KEY_PREFIX + userId),
                        token
                );
            } catch (RuntimeException exception) {
                log.warn("释放 Redis 分布式锁失败，将等待自动过期：{}",
                        exception.getMessage());
            }
            return;
        }

        if (handle.startsWith("local:")) {
            ReentrantLock localLock = localLock(userId);
            if (localLock.isHeldByCurrentThread()) {
                localLock.unlock();
            }
        }
    }

    private ReentrantLock localLock(String userId) {
        int index = Math.floorMod(userId.hashCode(), localLocks.length);
        return localLocks[index];
    }
}