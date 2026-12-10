package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hjl.oj.account.AccountProperties;
import com.hjl.oj.account.AccountCounters;
import com.hjl.oj.account.ClientIp;
import com.hjl.oj.account.EmailCodes;
import com.hjl.oj.account.Emails;
import com.hjl.oj.account.LoginSessions;
import com.hjl.oj.account.PasswordHasher;
import com.hjl.oj.account.PreviousLogin;
import com.hjl.oj.account.ProofOfWork;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.model.dto.user.EmailBindRequest;
import com.hjl.oj.model.dto.user.EmailCodeRequest;
import com.hjl.oj.model.dto.user.PasswordForgotRequest;
import com.hjl.oj.model.dto.user.PasswordResetRequest;
import com.hjl.oj.model.dto.user.UserLoginRequest;
import com.hjl.oj.model.dto.user.UserRegisterRequest;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.UserRoleEnum;
import com.hjl.oj.model.vo.LoginUserVO;
import com.hjl.oj.model.vo.PasswordForgotVO;
import com.hjl.oj.model.vo.PowChallengeVO;
import com.hjl.oj.model.vo.TempPasswordVO;
import com.hjl.oj.realtime.RealtimeHub;
import com.hjl.oj.service.AccountService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Pattern;


/**
 * 账号安全。频率和失败次数见 {@link AccountCounters}（线上在 Redis，发版不清零），验证码见 {@link EmailCodes}，
 * 人机校验见 {@link ProofOfWork}，密码哈希见 {@link PasswordHasher}
 */
@Slf4j
@Service
public class AccountServiceImpl implements AccountService {

    /**
     * 新注册的账号：4 到 20 位字母、数字、下划线（以前的账号不受影响）
     */
    private static final Pattern ACCOUNT = Pattern.compile("^[A-Za-z0-9_]{4,20}$");

    private static final int MIN_PASSWORD = 8;

    private static final int MAX_PASSWORD = 64;

    private static final int MAX_NAME = 20;

    /**
     * 临时密码的字符：去掉了容易看混的 0 O o 1 l I i
     */
    private static final String TEMP_CHARS = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private static final int TEMP_LENGTH = 10;

    private static final Duration DAY = Duration.ofDays(1);

    private static final String EMAIL_TAKEN = "这个邮箱已经绑定了别的账号";

    /**
     * 登录失败按账号计数时，账号名最多取这么长（登录时账号可以随便填，键不能跟着无限长）
     */
    private static final int MAX_ACCOUNT_KEY = 64;

    @Resource
    private UserService userService;

    @Resource
    private PasswordHasher passwordHasher;

    @Resource
    private ProofOfWork proofOfWork;

    @Resource
    private EmailCodes emailCodes;

    @Resource
    private AccountCounters attempts;

    @Resource
    private AccountProperties properties;

    @Resource
    private RealtimeHub realtimeHub;

    private final SecureRandom random = new SecureRandom();

    @Override
    public PowChallengeVO challenge(String purpose) {
        ProofOfWork.Challenge challenge = proofOfWork.issue(purpose);
        return new PowChallengeVO(challenge.challenge(), challenge.difficulty());
    }

    @Override
    public void sendEmailCode(EmailCodeRequest request, User loginUser, String ip) {
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR);
        String purpose = request.getPurpose();
        boolean register = PURPOSE_REGISTER.equals(purpose);
        ThrowUtils.throwIf(!register && !PURPOSE_BIND.equals(purpose), ErrorCode.PARAMS_ERROR, "用途不对");
        ThrowUtils.throwIf(!register && loginUser == null, ErrorCode.NOT_LOGIN_ERROR);
        String email = requireEmail(request.getEmail());
        proofOfWork.verify(request.getChallenge(), request.getNonce(), ProofOfWork.EMAIL);
        if (register) {
            ensureEmailFree(email, null);
            emailCodes.send(EmailCodes.Purpose.REGISTER, email, ip);
            return;
        }
        ThrowUtils.throwIf(email.equals(loginUser.getEmail()), ErrorCode.PARAMS_ERROR, "已经绑定了这个邮箱");
        ensureEmailFree(email, loginUser.getId());
        emailCodes.send(EmailCodes.Purpose.BIND, email, ip);
    }

    @Override
    public long register(UserRegisterRequest request, String ip) {
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR);
        String account = StringUtils.trimToEmpty(request.getUserAccount());
        String userName = StringUtils.trimToEmpty(request.getUserName());
        ThrowUtils.throwIf(!ACCOUNT.matcher(account).matches(), ErrorCode.PARAMS_ERROR,
                "账号要 4 到 20 位，只能用字母、数字和下划线");
        ThrowUtils.throwIf(userName.isEmpty(), ErrorCode.PARAMS_ERROR, "昵称不能为空");
        ThrowUtils.throwIf(userName.length() > MAX_NAME, ErrorCode.PARAMS_ERROR, "昵称最多 " + MAX_NAME + " 个字");
        checkNewPassword(request.getUserPassword(), request.getCheckPassword());
        String email = requireEmail(request.getEmail());
        ThrowUtils.throwIf(StringUtils.isBlank(request.getEmailCode()), ErrorCode.PARAMS_ERROR, "请填验证码");
        String ipKey = "register-ip:" + ip;
        if (attempts.count(ipKey, DAY) >= properties.getRegistrationsPerIpPerDay()) {
            throw new BusinessException(ErrorCode.ACCOUNT_RATE_LIMITED, "这个网络今天注册的账号太多了，明天再试");
        }
        long id;
        // 同一个账号同时注册只让一个进来
        synchronized (account.intern()) {
            ThrowUtils.throwIf(userService.count(new QueryWrapper<User>().eq("userAccount", account)) > 0,
                    ErrorCode.PARAMS_ERROR, "账号已被使用");
            ensureEmailFree(email, null);
            emailCodes.verify(EmailCodes.Purpose.REGISTER, email, request.getEmailCode());
            User user = new User();
            user.setUserAccount(account);
            user.setUserName(userName);
            user.setUserPassword(passwordHasher.hash(request.getUserPassword()));
            user.setEmail(email);
            user.setRegisterIp(ip);
            try {
                ThrowUtils.throwIf(!userService.save(user), ErrorCode.SYSTEM_ERROR, "注册失败，稍后再试");
            } catch (DuplicateKeyException e) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR, EMAIL_TAKEN);
            }
            id = user.getId();
        }
        attempts.record(ipKey, DAY, properties.getRegistrationsPerIpPerDay());
        return id;
    }

    @Override
    public LoginUserVO login(UserLoginRequest request, HttpServletRequest httpRequest) {
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR);
        String account = StringUtils.trimToEmpty(request.getUserAccount());
        String password = request.getUserPassword();
        ThrowUtils.throwIf(StringUtils.isAnyBlank(account, password), ErrorCode.PARAMS_ERROR, "请填账号和密码");
        String ip = ClientIp.of(httpRequest);
        Duration window = Duration.ofMinutes(properties.getLoginFailureWindowMinutes());
        String accountKey = loginKey(account);
        String ipKey = "login-ip:" + ip;
        boolean challenged = attempts.count(accountKey, window) >= properties.getLoginFailuresPerAccount()
                || attempts.count(ipKey, window) >= properties.getLoginFailuresPerIp();
        if (challenged) {
            ThrowUtils.throwIf(StringUtils.isAnyBlank(request.getChallenge(), request.getNonce()),
                    ErrorCode.CHALLENGE_REQUIRED, "密码输错太多次了，先完成验证");
            proofOfWork.verify(request.getChallenge(), request.getNonce(), ProofOfWork.LOGIN);
        }
        User user = userService.getOne(new QueryWrapper<User>().eq("userAccount", account));
        if (user == null || !passwordHasher.matches(password, user.getUserPassword())) {
            attempts.record(accountKey, window, properties.getLoginFailuresPerAccount());
            attempts.record(ipKey, window, properties.getLoginFailuresPerIp());
            log.info("登录失败：账号和密码对不上");
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "账号或密码错误");
        }
        ThrowUtils.throwIf(UserRoleEnum.BAN.getValue().equals(user.getUserRole()), ErrorCode.NO_AUTH_ERROR,
                "账号已被封禁");
        attempts.clear(accountKey);

        PreviousLogin previous = new PreviousLogin(user.getLastLoginTime(), user.getLastLoginIp());
        Date now = new Date();
        UpdateWrapper<User> update = new UpdateWrapper<User>().eq("id", user.getId())
                .set("lastLoginTime", now)
                .set("lastLoginIp", ip)
                // 登录不算改资料
                .setSql("updateTime = updateTime");
        if (passwordHasher.needsUpgrade(user.getUserPassword())) {
            String upgraded = passwordHasher.hash(password);
            update.set("userPassword", upgraded);
            user.setUserPassword(upgraded);
        }
        userService.update(update);
        user.setLastLoginTime(now);
        user.setLastLoginIp(ip);

        // 换一个会话 id（登录前别人塞给你的会话 id 就没用了），会话里只存用户 id、密码指纹和上次登录
        LoginSessions.signIn(httpRequest, user, previous);
        LoginUserVO vo = userService.getLoginUserVO(user);
        vo.setLastLoginTime(previous.time());
        vo.setLastLoginIp(previous.ip());
        return vo;
    }

    @Override
    public User changePassword(User loginUser, String oldPassword, String newPassword, String checkPassword) {
        ThrowUtils.throwIf(StringUtils.isAnyBlank(oldPassword, newPassword, checkPassword), ErrorCode.PARAMS_ERROR,
                "密码不能为空");
        checkNewPassword(newPassword, checkPassword);
        User user = userService.getById(loginUser.getId());
        ThrowUtils.throwIf(user == null, ErrorCode.NOT_LOGIN_ERROR);
        ThrowUtils.throwIf(!passwordHasher.matches(oldPassword, user.getUserPassword()), ErrorCode.PARAMS_ERROR,
                "原密码不对");
        user.setUserPassword(savePassword(user.getId(), newPassword));
        return user;
    }

    @Override
    public PasswordForgotVO forgotPassword(PasswordForgotRequest request, String ip) {
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR);
        String input = StringUtils.trimToEmpty(request.getAccount());
        ThrowUtils.throwIf(input.isEmpty(), ErrorCode.PARAMS_ERROR, "请填账号或邮箱");
        proofOfWork.verify(request.getChallenge(), request.getNonce(), ProofOfWork.EMAIL);
        if (input.contains("@")) {
            String email = requireEmail(input);
            // 邮箱没绑过账号时照样说发了：不告诉别人这个邮箱注册过没有
            if (findByEmail(email) != null) {
                emailCodes.send(EmailCodes.Purpose.RESET, email, ip);
            }
            return new PasswordForgotVO(Emails.mask(email));
        }
        User user = findByAccount(input);
        ThrowUtils.throwIf(user == null, ErrorCode.PARAMS_ERROR, "账号不存在");
        ThrowUtils.throwIf(StringUtils.isBlank(user.getEmail()), ErrorCode.PARAMS_ERROR,
                "这个账号没有绑定邮箱，请联系管理员重置密码");
        emailCodes.send(EmailCodes.Purpose.RESET, user.getEmail(), ip);
        return new PasswordForgotVO(Emails.mask(user.getEmail()));
    }

    @Override
    public void resetPassword(PasswordResetRequest request) {
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR);
        String input = StringUtils.trimToEmpty(request.getAccount());
        ThrowUtils.throwIf(input.isEmpty(), ErrorCode.PARAMS_ERROR, "请填账号或邮箱");
        ThrowUtils.throwIf(StringUtils.isBlank(request.getCode()), ErrorCode.PARAMS_ERROR, "请填验证码");
        checkNewPassword(request.getNewPassword(), request.getCheckPassword());
        User user = input.contains("@") ? findByEmail(requireEmail(input)) : findByAccount(input);
        ThrowUtils.throwIf(user == null || StringUtils.isBlank(user.getEmail()), ErrorCode.PARAMS_ERROR,
                "验证码已失效，请重新获取");
        emailCodes.verify(EmailCodes.Purpose.RESET, user.getEmail(), request.getCode());
        savePassword(user.getId(), request.getNewPassword());
        attempts.clear(loginKey(user.getUserAccount()));
    }

    @Override
    public User bindEmail(User loginUser, EmailBindRequest request) {
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR);
        String email = requireEmail(request.getEmail());
        ThrowUtils.throwIf(StringUtils.isBlank(request.getCode()), ErrorCode.PARAMS_ERROR, "请填验证码");
        ThrowUtils.throwIf(StringUtils.isBlank(request.getPassword()), ErrorCode.PARAMS_ERROR, "请填现在的密码");
        User user = userService.getById(loginUser.getId());
        ThrowUtils.throwIf(user == null, ErrorCode.NOT_LOGIN_ERROR);
        ThrowUtils.throwIf(!passwordHasher.matches(request.getPassword(), user.getUserPassword()),
                ErrorCode.PARAMS_ERROR, "密码不对");
        ThrowUtils.throwIf(email.equals(user.getEmail()), ErrorCode.PARAMS_ERROR, "已经绑定了这个邮箱");
        ensureEmailFree(email, user.getId());
        emailCodes.verify(EmailCodes.Purpose.BIND, email, request.getCode());
        try {
            userService.update(new UpdateWrapper<User>().eq("id", user.getId()).set("email", email));
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, EMAIL_TAKEN);
        }
        user.setEmail(email);
        return user;
    }

    @Override
    public TempPasswordVO resetPasswordByAdmin(User admin, long userId) {
        ThrowUtils.throwIf(admin.getId() == userId, ErrorCode.OPERATION_ERROR, "自己的密码在个人中心改");
        User user = userService.getById(userId);
        ThrowUtils.throwIf(user == null, ErrorCode.NOT_FOUND_ERROR, "用户不存在");
        String password = newTempPassword();
        savePassword(userId, password);
        attempts.clear(loginKey(user.getUserAccount()));
        return new TempPasswordVO(userId, password);
    }

    @Override
    public String newTempPassword() {
        StringBuilder password = new StringBuilder(TEMP_LENGTH);
        for (int i = 0; i < TEMP_LENGTH; i++) {
            password.append(TEMP_CHARS.charAt(random.nextInt(TEMP_CHARS.length())));
        }
        return password.toString();
    }

    /**
     * 存新密码，断开这个人的推送连接：别处登录着的会话在下次请求时发现密码变了、失效
     * （{@link UserServiceImpl#getLoginUser}），推送连接重连时也连不上了
     */
    private String savePassword(long userId, String rawPassword) {
        String hashed = passwordHasher.hash(rawPassword);
        boolean updated = userService.update(new UpdateWrapper<User>().eq("id", userId).set("userPassword", hashed));
        ThrowUtils.throwIf(!updated, ErrorCode.OPERATION_ERROR, "密码没改成功");
        realtimeHub.disconnect(userId);
        return hashed;
    }

    private void checkNewPassword(String password, String checkPassword) {
        ThrowUtils.throwIf(password == null || password.length() < MIN_PASSWORD, ErrorCode.PARAMS_ERROR,
                "密码至少 " + MIN_PASSWORD + " 位");
        ThrowUtils.throwIf(password.length() > MAX_PASSWORD, ErrorCode.PARAMS_ERROR,
                "密码最多 " + MAX_PASSWORD + " 位");
        ThrowUtils.throwIf(!password.equals(checkPassword), ErrorCode.PARAMS_ERROR, "两次输入的密码不一样");
    }

    private void ensureEmailFree(String email, Long exceptUserId) {
        QueryWrapper<User> query = new QueryWrapper<User>().eq("email", email)
                .ne(exceptUserId != null, "id", exceptUserId);
        ThrowUtils.throwIf(userService.count(query) > 0, ErrorCode.PARAMS_ERROR, EMAIL_TAKEN);
    }

    private User findByEmail(String email) {
        return userService.getOne(new QueryWrapper<User>().eq("email", email));
    }

    private User findByAccount(String account) {
        return userService.getOne(new QueryWrapper<User>().eq("userAccount", account));
    }

    private static String requireEmail(String email) {
        String normalized = Emails.normalize(email);
        ThrowUtils.throwIf(normalized == null, ErrorCode.PARAMS_ERROR, "邮箱格式不对");
        return normalized;
    }

    static String loginKey(String account) {
        return "login-account:" + StringUtils.left(StringUtils.defaultString(account), MAX_ACCOUNT_KEY)
                .toLowerCase(Locale.ROOT);
    }
}
