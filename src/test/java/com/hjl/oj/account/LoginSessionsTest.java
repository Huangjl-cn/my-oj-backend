package com.hjl.oj.account;

import com.hjl.oj.model.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Collections;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoginSessionsTest {

    @Test
    void signInKeepsOnlyTheIdAFingerprintAndThePreviousLogin() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        String before = request.getSession().getId();

        LoginSessions.signIn(request, user("hash-1"), new PreviousLogin(new Date(1_000), "9.9.9.9"));

        assertNotEquals(before, request.getSession().getId());
        assertEquals(7L, LoginSessions.userId(request));
        assertTrue(LoginSessions.passwordMatches(request, "hash-1"));
        assertFalse(LoginSessions.passwordMatches(request, "hash-2"));
        PreviousLogin previous = LoginSessions.previousLogin(request);
        assertEquals(new Date(1_000), previous.time());
        assertEquals("9.9.9.9", previous.ip());
        // 会话要序列化进 Redis：只放 Java 自带的类型，不放密码哈希
        Collections.list(request.getSession().getAttributeNames()).forEach(name -> {
            Object value = request.getSession().getAttribute(name);
            assertTrue(value instanceof Long || value instanceof String, name);
            assertNotEquals("hash-1", value, name);
        });
    }

    @Test
    void aFirstLoginHasNoPreviousTimeOrIp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        LoginSessions.signIn(request, user("hash-1"), null);

        PreviousLogin previous = LoginSessions.previousLogin(request);
        assertNull(previous.time());
        assertNull(previous.ip());
    }

    @Test
    void changingTheOwnPasswordKeepsThisSessionSigningOutEndsIt() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        LoginSessions.signIn(request, user("hash-1"), null);

        LoginSessions.passwordChanged(request, user("hash-2"));
        assertTrue(LoginSessions.passwordMatches(request, "hash-2"));

        LoginSessions.signOut(request);
        assertNull(LoginSessions.userId(request));
        assertFalse(LoginSessions.passwordMatches(request, "hash-2"));
        assertNull(LoginSessions.previousLogin(request));
    }

    @Test
    void readingWithoutASessionDoesNotCreateOne() {
        MockHttpServletRequest request = new MockHttpServletRequest();

        assertNull(LoginSessions.userId(request));
        assertFalse(LoginSessions.passwordMatches(request, "hash-1"));
        assertNull(LoginSessions.previousLogin(request));
        LoginSessions.passwordChanged(request, user("hash-1"));
        LoginSessions.signOut(request);

        assertNull(request.getSession(false));
    }

    private static User user(String passwordHash) {
        User user = new User();
        user.setId(7L);
        user.setUserPassword(passwordHash);
        return user;
    }
}
