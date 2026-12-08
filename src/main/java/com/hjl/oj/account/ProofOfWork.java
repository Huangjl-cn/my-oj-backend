package com.hjl.oj.account;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 看不见的人机校验（工作量证明）：后端出一道题，浏览器在后台找一个数 nonce，
 * 让 SHA-256(题目 + nonce) 的开头有 difficulty 个 0 比特（平均要试 2^difficulty 次，电脑上一秒以内）。
 * 正常用户感觉不到，用脚本成批注册、刷验证码就得为每一次付出计算。
 * <p>
 * 题目自带用途、难度、到期时间和签名（HMAC，密钥每次启动随机生成），后端不用存题目；
 * 用过的题目记到过期为止，同一道题不能用两次
 */
@Component
public class ProofOfWork {

    public static final String EMAIL = "email";

    public static final String LOGIN = "login";

    private static final int MAX_NONCE_LENGTH = 16;

    private final AccountProperties properties;

    private final LongSupplier clock;

    private final byte[] secret = new byte[32];

    private final SecureRandom random = new SecureRandom();

    /**
     * 用过的题目 → 到期时间（毫秒）
     */
    private final Map<String, Long> used = new ConcurrentHashMap<>();

    @Autowired
    public ProofOfWork(AccountProperties properties) {
        this(properties, System::currentTimeMillis);
    }

    ProofOfWork(AccountProperties properties, LongSupplier clock) {
        this.properties = properties;
        this.clock = clock;
        random.nextBytes(secret);
    }

    public record Challenge(String challenge, int difficulty) {
    }

    /**
     * 出一道题；用途不认识时按发验证码的难度
     */
    public Challenge issue(String purpose) {
        String kind = LOGIN.equals(purpose) ? LOGIN : EMAIL;
        int difficulty = difficultyOf(kind);
        long expires = clock.getAsLong() / 1000 + Math.max(30, properties.getPowTtlSeconds());
        byte[] salt = new byte[12];
        random.nextBytes(salt);
        String body = String.join(".", "v1", kind, String.valueOf(difficulty), String.valueOf(expires),
                Base64.getUrlEncoder().withoutPadding().encodeToString(salt));
        return new Challenge(body + "." + sign(body), difficulty);
    }

    /**
     * 校验答案并作废这道题；不对就抛「验证没通过」
     */
    public void verify(String challenge, String nonce, String purpose) {
        if (!check(challenge, nonce, purpose)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "验证没通过，请重试");
        }
    }

    boolean check(String challenge, String nonce, String purpose) {
        if (StringUtils.isAnyBlank(challenge, nonce) || nonce.length() > MAX_NONCE_LENGTH
                || !StringUtils.isNumeric(nonce)) {
            return false;
        }
        String[] parts = challenge.split("\\.");
        if (parts.length != 6) {
            return false;
        }
        String body = String.join(".", parts[0], parts[1], parts[2], parts[3], parts[4]);
        if (!MessageDigest.isEqual(sign(body).getBytes(StandardCharsets.UTF_8),
                parts[5].getBytes(StandardCharsets.UTF_8))) {
            return false;
        }
        if (!"v1".equals(parts[0]) || !parts[1].equals(purpose)) {
            return false;
        }
        int difficulty;
        long expires;
        try {
            difficulty = Integer.parseInt(parts[2]);
            expires = Long.parseLong(parts[3]);
        } catch (NumberFormatException e) {
            return false;
        }
        long now = clock.getAsLong();
        if (difficulty < difficultyOf(purpose) || now / 1000 > expires) {
            return false;
        }
        if (leadingZeroBits(sha256(challenge + nonce)) < difficulty) {
            return false;
        }
        sweep(now);
        // 只能用一次
        return used.putIfAbsent(challenge, expires * 1000) == null;
    }

    int difficultyOf(String purpose) {
        return LOGIN.equals(purpose) ? properties.getPowLoginDifficulty() : properties.getPowDifficulty();
    }

    static int leadingZeroBits(byte[] hash) {
        int bits = 0;
        for (byte b : hash) {
            if (b == 0) {
                bits += 8;
                continue;
            }
            bits += Integer.numberOfLeadingZeros(b & 0xff) - 24;
            break;
        }
        return bits;
    }

    static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    int usedCount() {
        return used.size();
    }

    private void sweep(long now) {
        used.values().removeIf(expires -> expires < now);
    }

    private String sign(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
