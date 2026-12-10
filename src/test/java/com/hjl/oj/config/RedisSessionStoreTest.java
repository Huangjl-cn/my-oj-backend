package com.hjl.oj.config;

import com.hjl.oj.account.AccountCounters;
import com.hjl.oj.account.EmailCodeStore;
import com.hjl.oj.account.RedisAccountCounters;
import com.hjl.oj.account.RedisEmailCodeStore;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.session.Session;
import org.springframework.session.data.redis.RedisSessionRepository;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 带 redis profile（和生产一样）时会话、账号的计数和验证码存在 Redis：只检查装配和配置，不连真的 Redis（启动时不建连接）。
 * 过期时间和 Cookie 沿用 server.servlet.session.*：Cookie 的路径必须是 /，取 /img/check/ 下的图时浏览器才会带上它
 */
@SpringBootTest
@ActiveProfiles({"dev", "test", "redis"})
class RedisSessionStoreTest {

    @Autowired
    private RedisConnectionFactory connectionFactory;

    @Autowired
    private RedisSessionRepository sessionRepository;

    @Autowired
    private SessionRepositoryFilter<?> sessionRepositoryFilter;

    @Autowired
    private CookieSerializer cookieSerializer;

    @Autowired
    private AccountCounters accountCounters;

    @Autowired
    private EmailCodeStore emailCodeStore;

    @Test
    void accountLimitsAndCodesLiveInRedisToo() {
        assertInstanceOf(RedisAccountCounters.class, accountCounters);
        assertInstanceOf(RedisEmailCodeStore.class, emailCodeStore);
    }

    @Test
    void redisCallsGiveUpAfterHalfASecond() {
        LettuceConnectionFactory lettuce = assertInstanceOf(LettuceConnectionFactory.class, connectionFactory);
        assertEquals(Duration.ofMillis(500), lettuce.getClientConfiguration().getCommandTimeout());
        assertEquals(Duration.ofMillis(500), lettuce.getClientConfiguration().getClientOptions().orElseThrow()
                .getSocketOptions().getConnectTimeout());
    }

    @Test
    void sessionsExpireLikeServletSessionsAndLiveUnderTheOjPrefix() {
        assertNotNull(sessionRepositoryFilter);
        // 新建的会话只在内存里，保存时才写 Redis（RedisSession 不公开，按 Session 接口用）
        Session session = sessionRepository.createSession();
        assertEquals(Duration.ofSeconds(2592000), session.getMaxInactiveInterval());
        assertEquals("oj:session:sessions:abc",
                ReflectionTestUtils.invokeMethod(sessionRepository, "getSessionKey", "abc"));
    }

    @Test
    void theSessionCookieCoversTheWholeSite() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setContextPath("/api");
        MockHttpServletResponse response = new MockHttpServletResponse();
        cookieSerializer.writeCookieValue(new CookieSerializer.CookieValue(request, response, "abc"));

        Cookie cookie = response.getCookie("SESSION");
        assertNotNull(cookie);
        assertEquals("/", cookie.getPath());
        assertEquals(2592000, cookie.getMaxAge());
        assertTrue(cookie.isHttpOnly());
    }
}
