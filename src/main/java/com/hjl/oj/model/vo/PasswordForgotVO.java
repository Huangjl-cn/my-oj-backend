package com.hjl.oj.model.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 忘记密码：验证码发到了哪个邮箱（打了码，如 ab***@qq.com）
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PasswordForgotVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String email;
}
