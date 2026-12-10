package com.hjl.oj.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 开发和测试默认不连 Redis：没有 Redis 连接，也就不启用 Spring Session，会话在进程里（clone 后只要 MySQL 就能跑）。
 * 连 Redis 的配置见 {@link RedisSessionStoreTest}
 */
@SpringBootTest
@ActiveProfiles({"dev", "test"})
class SessionStoreTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void devAndTestKeepSessionsInTheProcess() {
        assertTrue(context.getBeansOfType(RedisConnectionFactory.class).isEmpty());
        assertTrue(context.getBeansOfType(SessionRepositoryFilter.class).isEmpty());
    }
}
