package com.hjl.oj.account;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 连真 Redis 跑验证码存储的规则（Lua 脚本、SET NX），见 {@link RedisTestSupport}
 */
@EnabledIfEnvironmentVariable(named = "RUN_REDIS_TESTS", matches = "true")
class RedisEmailCodeStoreTest extends EmailCodeStoreContract {

    private static LettuceConnectionFactory factory;

    private static StringRedisTemplate redis;

    @BeforeAll
    static void connect() {
        factory = RedisTestSupport.fromEnv();
        redis = new StringRedisTemplate(factory);
    }

    @AfterAll
    static void disconnect() {
        factory.destroy();
    }

    @AfterEach
    void deleteKeys() {
        RedisTestSupport.deleteKeys(redis, RedisEmailCodeStore.CODE_PREFIX + prefix + "*");
        RedisTestSupport.deleteKeys(redis, RedisEmailCodeStore.COOLDOWN_PREFIX + prefix + "*");
    }

    @Override
    protected EmailCodeStore store() {
        return new RedisEmailCodeStore(redis);
    }

    @Override
    protected void passTime(long millis) {
        now.addAndGet(millis);
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void onlyTheHashIsStoredAndItExpires() {
        String key = prefix + "REGISTER:g@qq.com";
        store().save(key, ProofOfWork.sha256("email-code:123456"), Duration.ofMinutes(10));
        String redisKey = RedisEmailCodeStore.CODE_PREFIX + key;
        assertEquals(java.util.Set.of("h", "n"), redis.<String, String>opsForHash().keys(redisKey));
        String stored = redis.<String, String>opsForHash().get(redisKey, "h");
        assertTrue(stored != null && stored.length() == 64 && !stored.contains("123456"), stored);
        Long ttl = redis.getExpire(redisKey, TimeUnit.SECONDS);
        assertTrue(ttl != null && ttl > 590 && ttl <= 600, "ttl=" + ttl);
    }
}
