package com.hjl.oj.model.dto.user;

import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 绑定或更换邮箱：新邮箱、发到新邮箱的验证码，再输一次现在的密码（会话被别人拿到也改不了找回密码的邮箱）
 */
@Data
public class EmailBindRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String email;

    @ToString.Exclude
    private String code;

    @ToString.Exclude
    private String password;
}
