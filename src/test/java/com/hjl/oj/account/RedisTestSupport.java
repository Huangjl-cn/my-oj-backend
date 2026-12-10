package com.hjl.oj.account;

import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Set;

/**
 * 连真 Redis 的测试用：RUN_REDIS_TESTS=true 时才跑，地址用 REDIS_HOST（默认 localhost）、REDIS_PORT（默认 6379）、
 * REDIS_PASSWORD（没有就不带）。CI 里有一个 Redis 服务；本机可以用 tools 下的免安装版。
 * 每个测试类只动自己带随机前缀的键，跑完删掉
 */
final class RedisTestSupport {

    private RedisTestSupport() {
    }

    static LettuceConnectionFactory connect(String host, int port, String password, Duration timeout) {
        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(host, port);
        if (password != null && !password.isEmpty()) {
            config.setPassword(password);
        }
        LettuceClientConfiguration client = LettuceClientConfiguration.builder().commandTimeout(timeout).build();
        LettuceConnectionFactory factory = new LettuceConnectionFactory(config, client);
        factory.afterPropertiesSet();
        factory.start();
        return factory;
    }

    static LettuceConnectionFactory fromEnv() {
        String port = System.getenv("REDIS_PORT");
        return connect(envOr("REDIS_HOST", "localhost"), port == null ? 6379 : Integer.parseInt(port),
                System.getenv("REDIS_PASSWORD"), Duration.ofSeconds(2));
    }

    static void deleteKeys(StringRedisTemplate redis, String pattern) {
        Set<String> keys = redis.keys(pattern);
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }

    private static String envOr(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isEmpty() ? fallback : value;
    }
}
