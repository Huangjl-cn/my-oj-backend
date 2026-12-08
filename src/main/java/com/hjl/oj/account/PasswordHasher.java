package com.hjl.oj.account;

import cn.hutool.crypto.digest.BCrypt;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 密码哈希：新密码用 BCrypt（带随机盐、算得慢，库泄露了也难批量破解）。
 * 以前的密码是「固定盐 + MD5」，照样认，登录成功时换成 BCrypt（{@link #needsUpgrade}），不用迁移数据
 */
@Component
public class PasswordHasher {

    /**
     * 以前用的固定盐；只用来认老密码，不要再用它存新密码
     */
    private static final String LEGACY_SALT = "nelson";

    /**
     * BCrypt 的计算强度：2^10 轮，一次约几十毫秒
     */
    private static final int ROUNDS = 10;

    public String hash(String rawPassword) {
        return BCrypt.hashpw(rawPassword, BCrypt.gensalt(ROUNDS));
    }

    public boolean matches(String rawPassword, String stored) {
        if (rawPassword == null || stored == null || stored.isEmpty()) {
            return false;
        }
        if (isBcrypt(stored)) {
            try {
                return BCrypt.checkpw(rawPassword, stored);
            } catch (IllegalArgumentException e) {
                return false;
            }
        }
        byte[] legacy = DigestUtils.md5DigestAsHex((LEGACY_SALT + rawPassword).getBytes(StandardCharsets.UTF_8))
                .getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(legacy, stored.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 还是老的 MD5：登录成功时换掉
     */
    public boolean needsUpgrade(String stored) {
        return stored != null && !isBcrypt(stored);
    }

    private static boolean isBcrypt(String stored) {
        return stored.startsWith("$2a$") || stored.startsWith("$2b$") || stored.startsWith("$2y$");
    }
}
