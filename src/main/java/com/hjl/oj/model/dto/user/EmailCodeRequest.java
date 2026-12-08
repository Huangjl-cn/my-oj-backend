package com.hjl.oj.model.dto.user;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 发邮箱验证码：注册（register，不用登录）或绑定 / 更换邮箱（bind，要登录）。要带人机校验（用途 email）
 */
@Data
public class EmailCodeRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * register / bind
     */
    private String purpose;

    private String email;

    private String challenge;

    private String nonce;
}
