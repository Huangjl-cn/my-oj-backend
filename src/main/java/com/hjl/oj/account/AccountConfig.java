package com.hjl.oj.account;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 账号安全的计数和验证码存在哪：有 Redis 连接（线上、开发带 redis profile）就存 Redis，发版不清零；
 * 没有（开发、测试默认排除了 Redis 的自动配置）就存内存。Redis 运行中出错时回「稍后再试」，不退回内存
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(AccountProperties.class)
public class AccountConfig {

    @Bean
    AccountCounters accountCounters(ObjectProvider<StringRedisTemplate> redis) {
        StringRedisTemplate template = redis.getIfAvailable();
        if (template == null) {
            log.info("账号的计数和验证码存在内存里（没有 Redis 连接，重启清零）");
            return new MemoryAccountCounters();
        }
        log.info("账号的计数和验证码存在 Redis 里");
        return new RedisAccountCounters(template);
    }

    @Bean
    EmailCodeStore emailCodeStore(ObjectProvider<StringRedisTemplate> redis) {
        StringRedisTemplate template = redis.getIfAvailable();
        return template == null ? new MemoryEmailCodeStore() : new RedisEmailCodeStore(template);
    }
}
