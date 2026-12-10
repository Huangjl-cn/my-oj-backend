package com.hjl.oj.config;

import com.hjl.oj.account.AccountCounters;
import com.hjl.oj.account.EmailCodeStore;
import com.hjl.oj.account.MemoryAccountCounters;
import com.hjl.oj.account.MemoryEmailCodeStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 开发和测试默认不连 Redis：没有 Redis 连接，也就不启用 Spring Session，会话在进程里（clone 后只要 MySQL 就能跑）；
 * 账号的计数和验证码也在内存里。
 * 连 Redis 的配置见 {@link RedisSessionStoreTest}
 */
@SpringBootTest
@ActiveProfiles({"dev", "test"})
class SessionStoreTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private AccountCounters accountCounters;

    @Autowired
    private EmailCodeStore emailCodeStore;

    @Test
    void accountLimitsAndCodesStayInMemory() {
        assertInstanceOf(MemoryAccountCounters.class, accountCounters);
        assertInstanceOf(MemoryEmailCodeStore.class, emailCodeStore);
    }

    @Test
    void devAndTestKeepSessionsInTheProcess() {
        assertTrue(context.getBeansOfType(RedisConnectionFactory.class).isEmpty());
        assertTrue(context.getBeansOfType(SessionRepositoryFilter.class).isEmpty());
    }
}
