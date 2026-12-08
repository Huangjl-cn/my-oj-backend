package com.hjl.oj.account;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 这次登录之前的那一次（时间、IP），登录时放进会话，个人中心显示「上次登录」
 */
public record PreviousLogin(Date time, String ip) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
