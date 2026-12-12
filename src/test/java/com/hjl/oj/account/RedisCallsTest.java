package com.hjl.oj.account;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.RedisFailures;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Redis 连不上时回「稍后再试」，不退回内存（不需要真 Redis：连一个没人听的端口）
 */
class RedisCallsTest {

    @Test
    void anUnreachableRedisMeansTryLater() {
        LettuceConnectionFactory factory = RedisTestSupport.connect("127.0.0.1", 1, null, Duration.ofMillis(500));
        try {
            StringRedisTemplate redis = new StringRedisTemplate(factory);
            AccountCounters counters = new RedisAccountCounters(redis);
            EmailCodeStore store = new RedisEmailCodeStore(redis);
            for (Runnable call : new Runnable[]{
                    () -> counters.tryAcquire("x", 1, Duration.ofMinutes(1)),
                    () -> counters.count("x", Duration.ofMinutes(1)),
                    () -> store.startCooldown("x", Duration.ofMinutes(1)),
                    () -> store.check("x", new byte[32], 5)}) {
                BusinessException e = assertThrows(BusinessException.class, call::run);
                assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), e.getCode());
                assertEquals("服务暂时不可用，稍后再试", e.getMessage());
                // 带着原因：全局异常处理据此只记一行日志
                assertTrue(RedisFailures.isRedisFailure(e));
            }
        } finally {
            factory.destroy();
        }
    }
}
