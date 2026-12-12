package com.hjl.oj.exception;

import io.lettuce.core.RedisCommandTimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;

import static org.assertj.core.api.Assertions.assertThat;

class RedisFailuresTest {

    @Test
    void recognizesRedisErrorsAlsoWhenWrapped() {
        assertThat(RedisFailures.isRedisFailure(new RedisConnectionFailureException("Unable to connect"))).isTrue();
        assertThat(RedisFailures.isRedisFailure(new RedisSystemException("Error", new RuntimeException()))).isTrue();
        // 命令超时：Spring Data Redis 包成通用的 QueryTimeoutException
        assertThat(RedisFailures.isRedisFailure(new QueryTimeoutException("Redis command timed out",
                new RedisCommandTimeoutException("Command timed out")))).isTrue();
        assertThat(RedisFailures.isRedisFailure(new IllegalStateException("outer",
                new RedisConnectionFailureException("inner")))).isTrue();
    }

    @Test
    void otherErrorsAreNotRedisErrors() {
        // MySQL 查询超时也是 QueryTimeoutException，不能算成 Redis
        assertThat(RedisFailures.isRedisFailure(new QueryTimeoutException("Statement cancelled"))).isFalse();
        assertThat(RedisFailures.isRedisFailure(new IllegalStateException("坏了"))).isFalse();
        assertThat(RedisFailures.isRedisFailure(null)).isFalse();
    }

    @Test
    void briefIsTheInnermostCause() {
        String brief = RedisFailures.brief(new RedisConnectionFailureException("Unable to connect to Redis",
                new IllegalStateException("Connection refused: localhost/127.0.0.1:6379")));

        assertThat(brief).isEqualTo("IllegalStateException: Connection refused: localhost/127.0.0.1:6379");
    }
}
