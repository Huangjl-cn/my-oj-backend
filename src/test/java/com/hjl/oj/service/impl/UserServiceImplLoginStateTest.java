package com.hjl.oj.service.impl;

import com.hjl.oj.account.LoginSessions;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.mapper.UserMapper;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.LoginUserVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 会话里的登录态：密码在别处改了以后，这个会话作废
 */
class UserServiceImplLoginStateTest {

    private final UserMapper mapper = mock(UserMapper.class);

    private UserServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new UserServiceImpl();
        // ServiceImpl 的 baseMapper 是泛型字段，手动注入
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
    }

    @Test
    void theSameUserComesBackFromTheDatabase() {
        MockHttpServletRequest request = loggedIn(user("hash-1"));
        User fresh = user("hash-1");
        fresh.setUserName("新名字");
        when(mapper.selectById(1L)).thenReturn(fresh);
        assertEquals("新名字", service.getLoginUser(request).getUserName());
    }

    @Test
    void aChangedPasswordEndsTheSession() {
        MockHttpServletRequest request = loggedIn(user("hash-1"));
        when(mapper.selectById(1L)).thenReturn(user("hash-2"));
        BusinessException e = assertThrows(BusinessException.class, () -> service.getLoginUser(request));
        assertEquals(ErrorCode.NOT_LOGIN_ERROR.getCode(), e.getCode());
        assertNull(LoginSessions.userId(request));
        assertNull(service.getLoginUserPermitNull(request));
    }

    @Test
    void roleAndBanComeFromTheDatabaseNotTheSession() {
        MockHttpServletRequest request = loggedIn(user("hash-1"));
        User promoted = user("hash-1");
        promoted.setUserRole("admin");
        when(mapper.selectById(1L)).thenReturn(promoted);
        assertTrue(service.isAdmin(request));

        User banned = user("hash-1");
        banned.setUserRole("ban");
        when(mapper.selectById(1L)).thenReturn(banned);
        BusinessException e = assertThrows(BusinessException.class, () -> service.getLoginUser(request));
        assertEquals(ErrorCode.NO_AUTH_ERROR.getCode(), e.getCode());
        assertFalse(service.isAdmin(request));
    }

    @Test
    void aDeletedUserEndsTheSession() {
        MockHttpServletRequest request = loggedIn(user("hash-1"));
        when(mapper.selectById(1L)).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.getLoginUser(request));
        assertNull(LoginSessions.userId(request));
    }

    @Test
    void anonymousRequestsDoNotCreateASession() {
        // 不带 Cookie 的爬虫每个请求都建一个会话的话，一天几十万个、占几百 MB
        MockHttpServletRequest request = new MockHttpServletRequest();

        BusinessException e = assertThrows(BusinessException.class, () -> service.getLoginUser(request));
        assertEquals(ErrorCode.NOT_LOGIN_ERROR.getCode(), e.getCode());
        assertNull(service.getLoginUserPermitNull(request));
        assertFalse(service.isAdmin(request));
        assertNull(request.getSession(false));
    }

    @Test
    void logoutInvalidatesTheWholeSession() {
        MockHttpServletRequest request = loggedIn(user("hash-1"));
        MockHttpSession session = (MockHttpSession) request.getSession(false);

        assertTrue(service.userLogout(request));

        assertTrue(session.isInvalid());
        // 没有会话时退出：说没登录，也不新建会话
        MockHttpServletRequest anonymous = new MockHttpServletRequest();
        assertThrows(BusinessException.class, () -> service.userLogout(anonymous));
        assertNull(anonymous.getSession(false));
    }

    @Test
    void theLoginViewLeavesThePreviousLoginToTheCaller() {
        User user = user("hash-1");
        user.setLastLoginTime(new Date());
        user.setLastLoginIp("1.2.3.4");
        user.setEmail("a@qq.com");
        LoginUserVO vo = service.getLoginUserVO(user);
        assertEquals("a@qq.com", vo.getEmail());
        assertNull(vo.getLastLoginTime());
        assertNull(vo.getLastLoginIp());
    }

    private static MockHttpServletRequest loggedIn(User user) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        LoginSessions.signIn(request, user, null);
        return request;
    }

    private static User user(String password) {
        User user = new User();
        user.setId(1L);
        user.setUserAccount("alice");
        user.setUserPassword(password);
        user.setUserRole("user");
        return user;
    }
}
