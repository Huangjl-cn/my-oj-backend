package com.hjl.oj.account;

import org.apache.commons.lang3.StringUtils;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 邮箱地址：统一存小写、去掉首尾空白；格式只做基本检查（真假靠验证码）
 */
public final class Emails {

    public static final int MAX_LENGTH = 100;

    private static final Pattern FORMAT = Pattern.compile("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$");

    private Emails() {
    }

    /**
     * 格式不对返回 null
     */
    public static String normalize(String email) {
        String value = StringUtils.trimToNull(email);
        if (value == null || value.length() > MAX_LENGTH || !FORMAT.matcher(value).matches()
                || value.contains("..")) {
            return null;
        }
        return value.toLowerCase(Locale.ROOT);
    }

    /**
     * 打码给用户看：ab***@qq.com（名字只有一两个字时只留第一个）
     */
    public static String mask(String email) {
        if (email == null) {
            return null;
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        String name = email.substring(0, at);
        String keep = name.length() <= 2 ? name.substring(0, 1) : name.substring(0, 2);
        return keep + "***" + email.substring(at);
    }
}
