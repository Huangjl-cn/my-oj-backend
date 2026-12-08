package com.hjl.oj.model.dto.user;

import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 用户注册请求体：账号、昵称、密码，加上邮箱和发到邮箱的验证码
 */
@Data
public class UserRegisterRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 3191241716373120793L;

    private String userAccount;

    @ToString.Exclude
    private String userPassword;

    @ToString.Exclude
    private String checkPassword;

    private String userName;

    /**
     * 邮箱（找回密码用）
     */
    private String email;

    /**
     * 发到邮箱的 6 位验证码（/user/email/code，用途 register）
     */
    @ToString.Exclude
    private String emailCode;
}
