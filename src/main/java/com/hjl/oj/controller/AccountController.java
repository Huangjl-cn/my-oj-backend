package com.hjl.oj.controller;

import com.hjl.oj.account.ClientIp;
import com.hjl.oj.annotation.AuthCheck;
import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.common.ResultUtils;
import com.hjl.oj.constant.UserConstant;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.model.dto.user.AdminPasswordResetRequest;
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
import com.hjl.oj.service.AccountService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 账号：注册、登录、人机校验、邮箱验证码、找回密码、绑定邮箱、管理员重置密码。规则见 AGENTS.md「账号」，
 * 前端对接见 docs/frontend/account.md
 */
@RestController
@RequestMapping("/user")
public class AccountController {

    @Resource
    private AccountService accountService;

    @Resource
    private UserService userService;

    /**
     * 人机校验的题目：purpose 为 email（发验证码、找回密码）或 login（登录输错多了）
     */
    @GetMapping("/challenge")
    public BaseResponse<PowChallengeVO> getChallenge(@RequestParam(defaultValue = "email") String purpose) {
        return ResultUtils.success(accountService.challenge(purpose));
    }

    /**
     * 发邮箱验证码：register（注册，不用登录）、bind（绑定或更换邮箱，要登录）
     */
    @PostMapping("/email/code")
    public BaseResponse<Boolean> sendEmailCode(@RequestBody EmailCodeRequest emailCodeRequest,
                                               HttpServletRequest request) {
        boolean bind = emailCodeRequest != null && AccountService.PURPOSE_BIND.equals(emailCodeRequest.getPurpose());
        User loginUser = bind ? userService.getLoginUser(request) : null;
        accountService.sendEmailCode(emailCodeRequest, loginUser, ClientIp.of(request));
        return ResultUtils.success(true);
    }

    /**
     * 注册：账号、昵称、密码、邮箱和验证码
     */
    @PostMapping("/register")
    public BaseResponse<Long> userRegister(@RequestBody UserRegisterRequest userRegisterRequest,
                                           HttpServletRequest request) {
        return ResultUtils.success(accountService.register(userRegisterRequest, ClientIp.of(request)));
    }

    /**
     * 登录。这个账号或 IP 最近输错太多次时返回 42800，带上人机校验（purpose=login）再来
     */
    @PostMapping("/login")
    public BaseResponse<LoginUserVO> userLogin(@RequestBody UserLoginRequest userLoginRequest,
                                               HttpServletRequest request) {
        return ResultUtils.success(accountService.login(userLoginRequest, request));
    }

    /**
     * 忘记密码：把验证码发到绑定的邮箱，返回打了码的邮箱
     */
    @PostMapping("/password/forgot")
    public BaseResponse<PasswordForgotVO> forgotPassword(@RequestBody PasswordForgotRequest forgotRequest,
                                                         HttpServletRequest request) {
        return ResultUtils.success(accountService.forgotPassword(forgotRequest, ClientIp.of(request)));
    }

    /**
     * 用验证码设新密码；这个人登录着的会话全部失效
     */
    @PostMapping("/password/reset")
    public BaseResponse<Boolean> resetPassword(@RequestBody PasswordResetRequest resetRequest) {
        accountService.resetPassword(resetRequest);
        return ResultUtils.success(true);
    }

    /**
     * 绑定或更换邮箱（要输现在的密码）
     */
    @PostMapping("/email/bind")
    public BaseResponse<Boolean> bindEmail(@RequestBody EmailBindRequest bindRequest, HttpServletRequest request) {
        User loginUser = userService.getLoginUser(request);
        accountService.bindEmail(loginUser, bindRequest);
        return ResultUtils.success(true);
    }

    /**
     * 管理员给别人重置密码，返回临时密码（只在这次返回里出现）
     */
    @PostMapping("/admin/password/reset")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<TempPasswordVO> resetPasswordByAdmin(@RequestBody AdminPasswordResetRequest resetRequest,
                                                             HttpServletRequest request) {
        ThrowUtils.throwIf(resetRequest == null || resetRequest.getUserId() == null || resetRequest.getUserId() <= 0,
                ErrorCode.PARAMS_ERROR);
        User admin = userService.getLoginUser(request);
        return ResultUtils.success(accountService.resetPasswordByAdmin(admin, resetRequest.getUserId()));
    }
}
