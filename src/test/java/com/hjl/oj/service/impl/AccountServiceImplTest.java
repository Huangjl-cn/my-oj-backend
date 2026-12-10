package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hjl.oj.account.AccountProperties;
import com.hjl.oj.account.AccountCounters;
import com.hjl.oj.account.EmailCodes;
import com.hjl.oj.account.MemoryAccountCounters;
import com.hjl.oj.account.LoginSessions;
import com.hjl.oj.account.PasswordHasher;
import com.hjl.oj.account.PreviousLogin;
import com.hjl.oj.account.ProofOfWork;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.model.dto.user.EmailBindRequest;
import com.hjl.oj.model.dto.user.EmailCodeRequest;
import com.hjl.oj.model.dto.user.PasswordForgotRequest;
import com.hjl.oj.model.dto.user.PasswordResetRequest;
import com.hjl.oj.model.dto.user.UserLoginRequest;
import com.hjl.oj.model.dto.user.UserRegisterRequest;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.LoginUserVO;
import com.hjl.oj.model.vo.PasswordForgotVO;
import com.hjl.oj.model.vo.TempPasswordVO;
import com.hjl.oj.realtime.RealtimeHub;
import com.hjl.oj.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccountServiceImplTest {

    private static final String IP = "1.2.3.4";

    private final UserService userService = mock(UserService.class);

    private final ProofOfWork proofOfWork = mock(ProofOfWork.class);

    private final EmailCodes emailCodes = mock(EmailCodes.class);

    private final RealtimeHub realtimeHub = mock(RealtimeHub.class);

    private final PasswordHasher hasher = new PasswordHasher();

    private final AccountProperties properties = new AccountProperties();

    private final AccountCounters attempts = new MemoryAccountCounters();

    private AccountServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AccountServiceImpl();
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "passwordHasher", hasher);
        ReflectionTestUtils.setField(service, "proofOfWork", proofOfWork);
        ReflectionTestUtils.setField(service, "emailCodes", emailCodes);
        ReflectionTestUtils.setField(service, "attempts", attempts);
        ReflectionTestUtils.setField(service, "properties", properties);
        ReflectionTestUtils.setField(service, "realtimeHub", realtimeHub);
        when(userService.update(any(UpdateWrapper.class))).thenReturn(true);
        when(userService.getLoginUserVO(any(User.class))).thenAnswer(invocation -> new LoginUserVO());
    }

    // region 注册

    @Test
    void registerSavesABcryptPasswordTheEmailAndTheIp() {
        when(userService.save(any(User.class))).thenAnswer(invocation -> {
            invocation.<User>getArgument(0).setId(7L);
            return true;
        });
        long id = service.register(registerRequest(), IP);
        assertEquals(7L, id);
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userService).save(saved.capture());
        User user = saved.getValue();
        assertEquals("alice_01", user.getUserAccount());
        assertEquals("小A", user.getUserName());
        assertEquals("alice@qq.com", user.getEmail());
        assertEquals(IP, user.getRegisterIp());
        assertTrue(user.getUserPassword().startsWith("$2a$"));
        assertTrue(hasher.matches("password-1", user.getUserPassword()));
        verify(emailCodes).verify(EmailCodes.Purpose.REGISTER, "alice@qq.com", "123456");
    }

    @Test
    void registerChecksTheFormBeforeTouchingTheCode() {
        UserRegisterRequest badAccount = registerRequest();
        badAccount.setUserAccount("ab");
        assertMessage("账号要 4 到 20 位，只能用字母、数字和下划线", () -> service.register(badAccount, IP));
        UserRegisterRequest chinese = registerRequest();
        chinese.setUserAccount("小明小明");
        assertMessage("账号要 4 到 20 位，只能用字母、数字和下划线", () -> service.register(chinese, IP));
        UserRegisterRequest mismatch = registerRequest();
        mismatch.setCheckPassword("password-2");
        assertMessage("两次输入的密码不一样",() -> service.register(mismatch, IP));
        UserRegisterRequest badEmail = registerRequest();
        badEmail.setEmail("alice");
        assertMessage("邮箱格式不对", () -> service.register(badEmail, IP));
        UserRegisterRequest noCode = registerRequest();
        noCode.setEmailCode(" ");
        assertMessage("请填验证码", () -> service.register(noCode, IP));
        verify(emailCodes, never()).verify(any(), anyString(), anyString());
    }

    @Test
    void registerRefusesTakenAccountsAndEmails() {
        when(userService.count(any(Wrapper.class))).thenReturn(1L);
        assertMessage("账号已被使用", () -> service.register(registerRequest(), IP));
        when(userService.count(any(Wrapper.class))).thenReturn(0L, 1L);
        assertMessage("这个邮箱已经绑定了别的账号", () -> service.register(registerRequest(), IP));
        verify(userService, never()).save(any(User.class));
    }

    @Test
    void aWrongCodeSavesNothing() {
        doThrow(new BusinessException(ErrorCode.PARAMS_ERROR, "验证码不对"))
                .when(emailCodes).verify(any(), anyString(), anyString());
        assertMessage("验证码不对", () -> service.register(registerRequest(), IP));
        verify(userService, never()).save(any(User.class));
    }

    @Test
    void aRaceOnTheEmailBecomesAClearMessage() {
        when(userService.save(any(User.class))).thenThrow(new DuplicateKeyException("uk_email"));
        assertMessage("这个邮箱已经绑定了别的账号", () -> service.register(registerRequest(), IP));
    }

    @Test
    void oneNetworkCanOnlyRegisterAFewAccountsADay() {
        properties.setRegistrationsPerIpPerDay(2);
        when(userService.save(any(User.class))).thenAnswer(invocation -> {
            invocation.<User>getArgument(0).setId(1L);
            return true;
        });
        service.register(registerRequest(), IP);
        service.register(registerRequest(), IP);
        BusinessException e = assertThrows(BusinessException.class, () -> service.register(registerRequest(), IP));
        assertEquals(ErrorCode.ACCOUNT_RATE_LIMITED.getCode(), e.getCode());
        service.register(registerRequest(), "5.6.7.8");
    }

    // endregion

    // region 发验证码、找回密码

    @Test
    void sendingARegisterCodeNeedsTheChallengeAndAFreeEmail() {
        EmailCodeRequest request = codeRequest("register", "Alice@QQ.com");
        service.sendEmailCode(request, null, IP);
        verify(proofOfWork).verify("c", "1", ProofOfWork.EMAIL);
        verify(emailCodes).send(EmailCodes.Purpose.REGISTER, "alice@qq.com", IP);

        when(userService.count(any(Wrapper.class))).thenReturn(1L);
        assertMessage("这个邮箱已经绑定了别的账号", () -> service.sendEmailCode(request, null, IP));
    }

    @Test
    void bindCodesNeedLoginAndANewEmail() {
        BusinessException notLogin = assertThrows(BusinessException.class,
                () -> service.sendEmailCode(codeRequest("bind", "bob@qq.com"), null, IP));
        assertEquals(ErrorCode.NOT_LOGIN_ERROR.getCode(), notLogin.getCode());
        User me = user(1L, "alice", hasher.hash("password-1"));
        me.setEmail("bob@qq.com");
        assertMessage("已经绑定了这个邮箱", () -> service.sendEmailCode(codeRequest("bind", "bob@qq.com"), me, IP));
        service.sendEmailCode(codeRequest("bind", "carol@qq.com"), me, IP);
        verify(emailCodes).send(EmailCodes.Purpose.BIND, "carol@qq.com", IP);
        assertMessage("用途不对", () -> service.sendEmailCode(codeRequest("other", "x@qq.com"), me, IP));
    }

    @Test
    void forgotByAccountSendsToTheBoundEmail() {
        User alice = user(1L, "alice", hasher.hash("password-1"));
        alice.setEmail("alice@qq.com");
        when(userService.getOne(any(Wrapper.class))).thenReturn(alice);
        PasswordForgotVO result = service.forgotPassword(forgotRequest("alice"), IP);
        assertEquals("al***@qq.com", result.getEmail());
        verify(proofOfWork).verify("c", "1", ProofOfWork.EMAIL);
        verify(emailCodes).send(EmailCodes.Purpose.RESET, "alice@qq.com", IP);
    }

    @Test
    void forgotExplainsWhenThereIsNoWayToReachThePerson() {
        assertMessage("账号不存在", () -> service.forgotPassword(forgotRequest("nobody"), IP));
        when(userService.getOne(any(Wrapper.class))).thenReturn(user(1L, "alice", "x"));
        assertMessage("这个账号没有绑定邮箱，请联系管理员重置密码",
                () -> service.forgotPassword(forgotRequest("alice"), IP));
        verify(emailCodes, never()).send(any(), anyString(), anyString());
    }

    @Test
    void forgotByAnUnknownEmailLooksTheSameButSendsNothing() {
        PasswordForgotVO result = service.forgotPassword(forgotRequest("Who@QQ.com"), IP);
        assertEquals("wh***@qq.com", result.getEmail());
        verify(emailCodes, never()).send(any(), anyString(), anyString());
    }

    @Test
    void resetSetsANewPasswordAndKicksOtherSessions() {
        User alice = user(1L, "alice", hasher.hash("password-1"));
        alice.setEmail("alice@qq.com");
        when(userService.getOne(any(Wrapper.class))).thenReturn(alice);
        PasswordResetRequest request = new PasswordResetRequest();
        request.setAccount("alice");
        request.setCode("123456");
        request.setNewPassword("password-2");
        request.setCheckPassword("password-2");
        service.resetPassword(request);
        verify(emailCodes).verify(EmailCodes.Purpose.RESET, "alice@qq.com", "123456");
        assertTrue(hasher.matches("password-2", savedPassword()));
        verify(realtimeHub).disconnect(1L);
    }

    @Test
    void resetWithoutAKnownAccountSaysTheCodeIsGone() {
        PasswordResetRequest request = new PasswordResetRequest();
        request.setAccount("x@qq.com");
        request.setCode("123456");
        request.setNewPassword("password-2");
        request.setCheckPassword("password-2");
        assertMessage("验证码已失效，请重新获取", () -> service.resetPassword(request));
        verify(userService, never()).update(any(UpdateWrapper.class));
    }

    // endregion

    // region 登录

    @Test
    void loginWritesTheSessionAndRemembersThePreviousLogin() {
        User alice = user(1L, "alice", hasher.hash("password-1"));
        Date before = new Date(1_000);
        alice.setLastLoginTime(before);
        alice.setLastLoginIp("9.9.9.9");
        when(userService.getOne(any(Wrapper.class))).thenReturn(alice);
        MockHttpServletRequest http = http();
        String oldSession = http.getSession().getId();
        LoginUserVO vo = service.login(loginRequest("alice", "password-1"), http);
        assertEquals(before, vo.getLastLoginTime());
        assertEquals("9.9.9.9", vo.getLastLoginIp());
        assertNotEquals(oldSession, http.getSession().getId());
        assertEquals(1L, LoginSessions.userId(http));
        assertTrue(LoginSessions.passwordMatches(http, alice.getUserPassword()));
        assertEquals(IP, alice.getLastLoginIp());
        PreviousLogin previous = LoginSessions.previousLogin(http);
        assertEquals("9.9.9.9", previous.ip());
        assertEquals(before, previous.time());
        // 会话里只有 Java 自带的类型，没有 User，也没有密码哈希
        java.util.Collections.list(http.getSession().getAttributeNames()).forEach(name -> {
            Object value = http.getSession().getAttribute(name);
            assertTrue(value instanceof Long || value instanceof String, name + " 是 " + value.getClass());
            assertNotEquals(alice.getUserPassword(), value, name);
        });
        String sql = updateSql();
        assertTrue(sql.contains("lastLoginTime") && sql.contains("lastLoginIp"), sql);
        assertTrue(sql.contains("updateTime = updateTime"), sql);
        assertTrue(!sql.contains("userPassword"), "BCrypt 的密码不用换：" + sql);
    }

    @Test
    void loginUpgradesAnOldMd5Password() {
        User admin = user(1L, "admin", "8c03c9839cb10c023d7ea362e4b42f69");
        when(userService.getOne(any(Wrapper.class))).thenReturn(admin);
        service.login(loginRequest("admin", "12345678"), http());
        assertTrue(admin.getUserPassword().startsWith("$2a$"));
        assertTrue(hasher.matches("12345678", admin.getUserPassword()));
        assertTrue(updateSql().contains("userPassword"));
    }

    @Test
    void wrongPasswordsLeadToAChallengeAfterFiveTries() {
        when(userService.getOne(any(Wrapper.class))).thenReturn(user(1L, "alice", hasher.hash("password-1")));
        for (int i = 0; i < 5; i++) {
            assertMessage("账号或密码错误", () -> service.login(loginRequest("alice", "wrong-pass"), http()));
        }
        // 第 6 次：没带人机校验
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.login(loginRequest("Alice", "password-1"), http()));
        assertEquals(ErrorCode.CHALLENGE_REQUIRED.getCode(), e.getCode());
        // 带了就能进，成功后清零
        UserLoginRequest withChallenge = loginRequest("alice", "password-1");
        withChallenge.setChallenge("c");
        withChallenge.setNonce("1");
        service.login(withChallenge, http());
        verify(proofOfWork).verify("c", "1", ProofOfWork.LOGIN);
        service.login(loginRequest("alice", "password-1"), http());
    }

    @Test
    void loginFailureKeysIgnoreCaseAndStayShort() {
        assertEquals(AccountServiceImpl.loginKey("alice"), AccountServiceImpl.loginKey("ALICE"));
        // 登录时账号可以随便填：再长也只取开头 64 个字符当键
        String key = AccountServiceImpl.loginKey("x".repeat(10_000));
        assertEquals("login-account:".length() + 64, key.length());
    }

    @Test
    void unknownAccountsCountAsFailuresTooAndBannedPeopleCannotLogIn() {
        assertMessage("账号或密码错误", () -> service.login(loginRequest("ghost", "password-1"), http()));
        User banned = user(2L, "bad", hasher.hash("password-1"));
        banned.setUserRole("ban");
        when(userService.getOne(any(Wrapper.class))).thenReturn(banned);
        assertMessage("账号已被封禁", () -> service.login(loginRequest("bad", "password-1"), http()));
    }

    // endregion

    // region 改密码、绑定邮箱、管理员重置

    @Test
    void changingThePasswordNeedsTheOldOne() {
        User alice = user(1L, "alice", hasher.hash("password-1"));
        when(userService.getById(1L)).thenReturn(alice);
        assertMessage("原密码不对", () -> service.changePassword(alice, "nope-nope", "password-2", "password-2"));
        User updated = service.changePassword(alice, "password-1", "password-2", "password-2");
        assertTrue(hasher.matches("password-2", updated.getUserPassword()));
        verify(realtimeHub).disconnect(1L);
    }

    @Test
    void bindingAnEmailNeedsThePasswordAndTheCode() {
        User alice = user(1L, "alice", hasher.hash("password-1"));
        when(userService.getById(1L)).thenReturn(alice);
        EmailBindRequest request = new EmailBindRequest();
        request.setEmail("New@QQ.com");
        request.setCode("123456");
        request.setPassword("wrong-pass");
        assertMessage("密码不对", () -> service.bindEmail(alice, request));
        request.setPassword("password-1");
        User updated = service.bindEmail(alice, request);
        assertEquals("new@qq.com", updated.getEmail());
        verify(emailCodes).verify(EmailCodes.Purpose.BIND, "new@qq.com", "123456");
    }

    @Test
    void adminResetGivesATemporaryPassword() {
        User admin = user(1L, "admin", "x");
        User bob = user(2L, "bob", hasher.hash("password-1"));
        when(userService.getById(2L)).thenReturn(bob);
        assertMessage("自己的密码在个人中心改", () -> service.resetPasswordByAdmin(admin, 1L));
        TempPasswordVO result = service.resetPasswordByAdmin(admin, 2L);
        assertEquals(2L, result.getUserId());
        assertEquals(10, result.getPassword().length());
        assertTrue(result.getPassword().matches("[a-zA-Z2-9]+"));
        assertTrue(hasher.matches(result.getPassword(), savedPassword()));
        verify(realtimeHub).disconnect(2L);
        assertMessage("用户不存在", () -> service.resetPasswordByAdmin(admin, 3L));
    }

    @Test
    void temporaryPasswordsDifferAndAvoidLookAlikeCharacters() {
        String first = service.newTempPassword();
        assertNotEquals(first, service.newTempPassword());
        for (int i = 0; i < 50; i++) {
            String password = service.newTempPassword();
            assertTrue(password.chars().noneMatch(c -> "0Oo1lIi".indexOf(c) >= 0), password);
        }
    }

    // endregion

    private String savedPassword() {
        ArgumentCaptor<UpdateWrapper> captor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(userService, atLeastOnce()).update(captor.capture());
        UpdateWrapper<?> wrapper = captor.getValue();
        assertTrue(wrapper.getSqlSet().contains("userPassword"), wrapper.getSqlSet());
        Object value = wrapper.getParamNameValuePairs().values().stream()
                .filter(v -> v instanceof String s && s.startsWith("$2a$"))
                .findFirst().orElse(null);
        assertNotNull(value);
        return (String) value;
    }

    private String updateSql() {
        ArgumentCaptor<UpdateWrapper> captor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(userService).update(captor.capture());
        return captor.getValue().getSqlSet();
    }

    private static MockHttpServletRequest http() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Real-IP", IP);
        return request;
    }

    private static User user(long id, String account, String password) {
        User user = new User();
        user.setId(id);
        user.setUserAccount(account);
        user.setUserPassword(password);
        user.setUserRole("user");
        return user;
    }

    private static UserRegisterRequest registerRequest() {
        UserRegisterRequest request = new UserRegisterRequest();
        request.setUserAccount("alice_01");
        request.setUserName(" 小A ");
        request.setUserPassword("password-1");
        request.setCheckPassword("password-1");
        request.setEmail("Alice@QQ.com");
        request.setEmailCode("123456");
        return request;
    }

    private static UserLoginRequest loginRequest(String account, String password) {
        UserLoginRequest request = new UserLoginRequest();
        request.setUserAccount(account);
        request.setUserPassword(password);
        return request;
    }

    private static EmailCodeRequest codeRequest(String purpose, String email) {
        EmailCodeRequest request = new EmailCodeRequest();
        request.setPurpose(purpose);
        request.setEmail(email);
        request.setChallenge("c");
        request.setNonce("1");
        return request;
    }

    private static PasswordForgotRequest forgotRequest(String account) {
        PasswordForgotRequest request = new PasswordForgotRequest();
        request.setAccount(account);
        request.setChallenge("c");
        request.setNonce("1");
        return request;
    }

    private static void assertMessage(String message, Executable executable) {
        BusinessException e = assertThrows(BusinessException.class, executable);
        assertEquals(message, e.getMessage());
    }
}
