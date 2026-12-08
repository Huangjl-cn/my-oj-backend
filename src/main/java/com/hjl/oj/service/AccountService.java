package com.hjl.oj.service;

import com.hjl.oj.model.dto.user.EmailBindRequest;
import com.hjl.oj.model.dto.user.EmailCodeRequest;
import com.hjl.oj.model.dto.user.PasswordForgotRequest;
import com.hjl.oj.model.dto.user.PasswordResetRequest;
import com.hjl.oj.model.dto.user.UserLoginRequest;
import com.hjl.oj.model.dto.user.UserRegisterRequest;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.LoginUserVO;
import com.hjl.oj.model.vo.PasswordForgotVO;
import com.hjl.oj.model.vo.PowChallengeVO;
import com.hjl.oj.model.vo.TempPasswordVO;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 账号安全：注册（验证邮箱）、登录（输错多了要人机校验）、改密码、找回密码、绑定邮箱、管理员重置密码。
 * 规则见 AGENTS.md「账号」
 */
public interface AccountService {

    /**
     * 邮箱验证码的用途：注册
     */
    String PURPOSE_REGISTER = "register";

    /**
     * 邮箱验证码的用途：绑定或更换邮箱（要登录）
     */
    String PURPOSE_BIND = "bind";

    /**
     * 出一道人机校验的题：purpose 为 email（发验证码）或 login（登录输错多了）
     */
    PowChallengeVO challenge(String purpose);

    /**
     * 发邮箱验证码：register 不用登录；bind 要登录（loginUser 不为空）
     */
    void sendEmailCode(EmailCodeRequest request, User loginUser, String ip);

    /**
     * 注册，返回新用户 id
     */
    long register(UserRegisterRequest request, String ip);

    /**
     * 登录：成功时写会话（换一个会话 id），记下登录时间和 IP；老的 MD5 密码顺手换成 BCrypt
     */
    LoginUserVO login(UserLoginRequest request, HttpServletRequest httpRequest);

    /**
     * 改自己的密码；返回改完的用户（调用方更新会话）。其他地方登录的会话随之失效
     */
    User changePassword(User loginUser, String oldPassword, String newPassword, String checkPassword);

    /**
     * 忘记密码：把验证码发到绑定的邮箱
     */
    PasswordForgotVO forgotPassword(PasswordForgotRequest request, String ip);

    /**
     * 用验证码设新密码；这个人所有登录着的会话都失效
     */
    void resetPassword(PasswordResetRequest request);

    /**
     * 绑定或更换邮箱，返回改完的用户
     */
    User bindEmail(User loginUser, EmailBindRequest request);

    /**
     * 管理员给别人重置密码，返回临时密码
     */
    TempPasswordVO resetPasswordByAdmin(User admin, long userId);

    /**
     * 生成一个临时密码（管理员新建用户时用）
     */
    String newTempPassword();
}
