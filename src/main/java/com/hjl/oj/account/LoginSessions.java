package com.hjl.oj.account;

import cn.hutool.crypto.digest.DigestUtil;
import com.hjl.oj.model.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.apache.commons.lang3.StringUtils;

import java.util.Date;
import java.util.Objects;

/**
 * 登录会话里存什么、怎么读写：只存用户 id、密码指纹和上次登录的时间、IP，都是 Java 自带的类型。
 *
 * <p>会话放进 Redis 以后要序列化。存整个 User 的话，User 加字段、改字段以后旧会话就读不出来，
 * 密码哈希也会写进 Redis；角色这类字段还会是登录那一刻的旧值。现在用户每次都从库里重新取
 * （{@code UserService.getLoginUser}），会话里的密码指纹和库里的对不上（在别处改了密码、找回、被管理员重置）就当作没登录。
 *
 * <p>读的地方都用 {@code getSession(false)}：没登录的请求不新建会话。
 */
public final class LoginSessions {

    static final String USER_ID = "login_user_id";

    static final String PASSWORD_FINGERPRINT = "login_password_fp";

    static final String PREVIOUS_LOGIN_TIME = "previous_login_time";

    static final String PREVIOUS_LOGIN_IP = "previous_login_ip";

    private LoginSessions() {
    }

    /**
     * 登录：换一个会话 id（登录前别人塞给你的会话 id 就没用了），记下用户和这次之前那一次登录
     */
    public static void signIn(HttpServletRequest request, User user, PreviousLogin previous) {
        HttpSession session = request.getSession();
        request.changeSessionId();
        session.setAttribute(USER_ID, user.getId());
        session.setAttribute(PASSWORD_FINGERPRINT, fingerprint(user.getUserPassword()));
        Date time = previous == null ? null : previous.time();
        session.setAttribute(PREVIOUS_LOGIN_TIME, time == null ? null : time.getTime());
        session.setAttribute(PREVIOUS_LOGIN_IP, previous == null ? null : previous.ip());
    }

    /**
     * 会话里的用户 id；没有会话、没登录时返回 null
     */
    public static Long userId(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        return session == null ? null : (Long) session.getAttribute(USER_ID);
    }

    /**
     * 会话里的密码指纹和这个密码哈希对得上（登录以后没在别处改过密码）
     */
    public static boolean passwordMatches(HttpServletRequest request, String passwordHash) {
        HttpSession session = request.getSession(false);
        return session != null
                && Objects.equals(session.getAttribute(PASSWORD_FINGERPRINT), fingerprint(passwordHash));
    }

    /**
     * 自己改了密码：这个会话接着用（别处的会话指纹对不上，失效）
     */
    public static void passwordChanged(HttpServletRequest request, User user) {
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(USER_ID) != null) {
            session.setAttribute(PASSWORD_FINGERPRINT, fingerprint(user.getUserPassword()));
        }
    }

    /**
     * 去掉登录态（会话留着）：密码在别处改过、账号没了
     */
    public static void signOut(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.removeAttribute(USER_ID);
            session.removeAttribute(PASSWORD_FINGERPRINT);
        }
    }

    /**
     * 这次之前那一次登录；没有会话或者第一次登录时返回 null
     */
    public static PreviousLogin previousLogin(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null || session.getAttribute(USER_ID) == null) {
            return null;
        }
        Long time = (Long) session.getAttribute(PREVIOUS_LOGIN_TIME);
        String ip = (String) session.getAttribute(PREVIOUS_LOGIN_IP);
        return new PreviousLogin(time == null ? null : new Date(time), ip);
    }

    /**
     * 密码哈希的指纹：会话里不存密码哈希本身
     */
    static String fingerprint(String passwordHash) {
        return DigestUtil.sha256Hex(StringUtils.defaultString(passwordHash));
    }
}
