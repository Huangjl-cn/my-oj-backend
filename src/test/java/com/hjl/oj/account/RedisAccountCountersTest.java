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

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 连真 Redis 跑账号计数的规则（Lua 脚本），见 {@link RedisTestSupport}
 */
@EnabledIfEnvironmentVariable(named = "RUN_REDIS_TESTS", matches = "true")
class RedisAccountCountersTest extends AccountCountersContract {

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
        RedisTestSupport.deleteKeys(redis, RedisAccountCounters.PREFIX + prefix + "*");
    }

    @Override
    protected AccountCounters counters() {
        return new RedisAccountCounters(redis, now::get);
    }

    @Test
    void keysExpireWithTheirWindow() {
        String key = prefix + "ttl";
        counters().record(key, Duration.ofMinutes(15), 5);
        counters().tryAcquire(prefix + "ttl2", 3, Duration.ofDays(1));
        Long ttl = redis.getExpire(RedisAccountCounters.PREFIX + key, TimeUnit.SECONDS);
        Long ttl2 = redis.getExpire(RedisAccountCounters.PREFIX + prefix + "ttl2", TimeUnit.SECONDS);
        assertTrue(ttl != null && ttl > 0 && ttl <= 15 * 60, "ttl=" + ttl);
        assertTrue(ttl2 != null && ttl2 > 15 * 60 && ttl2 <= 24 * 3600, "ttl2=" + ttl2);
    }
}
