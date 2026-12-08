package com.hjl.oj.model.dto.user;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 忘记密码：填账号或绑定的邮箱，验证码发到绑定的邮箱。要带人机校验（用途 email）
 */
@Data
public class PasswordForgotRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 账号或邮箱（带 @ 的当邮箱）
     */
    private String account;

    private String challenge;

    private String nonce;
}
