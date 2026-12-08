package com.hjl.oj.model.dto.user;

import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 用户登录请求。这个账号或 IP 最近输错太多次时要带人机校验（challenge + nonce，用途 login），
 * 没带会返回 42800
 */
@Data
public class UserLoginRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 3191241716373120793L;

    private String userAccount;

    @ToString.Exclude
    private String userPassword;

    /**
     * 人机校验的题目（/user/challenge）
     */
    private String challenge;

    /**
     * 算出来的答案
     */
    private String nonce;
}
