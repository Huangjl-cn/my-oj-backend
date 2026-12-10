package com.hjl.oj.account;

import java.util.Date;

/**
 * 这次登录之前的那一次（时间、IP），登录时记进会话（{@link LoginSessions}），个人中心显示「上次登录」
 */
public record PreviousLogin(Date time, String ip) {
}
