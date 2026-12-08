package com.hjl.oj.model.dto.user;

import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 用邮箱验证码设新密码
 */
@Data
public class PasswordResetRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 和发验证码时填的一样：账号或邮箱
     */
    private String account;

    @ToString.Exclude
    private String code;

    @ToString.Exclude
    private String newPassword;

    @ToString.Exclude
    private String checkPassword;
}
