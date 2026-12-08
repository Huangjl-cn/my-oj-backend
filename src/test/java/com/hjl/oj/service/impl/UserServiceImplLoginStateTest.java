package com.hjl.oj.service.impl;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.constant.UserConstant;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.mapper.UserMapper;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.LoginUserVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
        assertNull(request.getSession().getAttribute(UserConstant.USER_LOGIN_STATE));
        assertNull(service.getLoginUserPermitNull(request));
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
        request.getSession().setAttribute(UserConstant.USER_LOGIN_STATE, user);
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
