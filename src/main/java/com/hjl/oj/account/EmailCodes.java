package com.hjl.oj.account;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;

/**
 * 邮箱验证码：6 位数字，10 分钟有效，最多试 5 次，用过就作废，只存哈希。
 * 发之前查频率：同一邮箱同一用途 60 秒一次、一个邮箱一天 10 封、一个 IP 一天 20 封、全站一天 200 封。
 * 验证码和冷却存在 {@link EmailCodeStore}，频率记在 {@link AccountCounters}：线上都在 Redis，发版后照样有效
 */
@Slf4j
@Component
public class EmailCodes {

    /**
     * 用途：注册、找回密码、绑定邮箱。同一个邮箱不同用途的验证码互不相干
     */
    public enum Purpose {
        REGISTER("验证你的邮箱", "注册 MyOJ 账号"),
        RESET("重置密码", "找回 MyOJ 账号的密码"),
        BIND("绑定邮箱", "给 MyOJ 账号绑定这个邮箱");

        private final String title;

        private final String action;

        Purpose(String title, String action) {
            this.title = title;
            this.action = action;
        }

        /**
         * 邮件里的标题
         */
        String title() {
            return title;
        }

        /**
         * 「你正在……」
         */
        String action() {
            return action;
        }
    }

    private static final Duration DAY = Duration.ofDays(1);

    private final AccountProperties properties;

    private final AccountMailer mailer;

    private final AccountCounters counter;

    private final EmailCodeStore store;

    private final SecureRandom random = new SecureRandom();

    @Autowired
    public EmailCodes(AccountProperties properties, AccountMailer mailer, AccountCounters counter,
                      EmailCodeStore store) {
        this.properties = properties;
        this.mailer = mailer;
        this.counter = counter;
        this.store = store;
    }

    /**
     * 发一封验证码。email 要先 {@link Emails#normalize} 过
     */
    public void send(Purpose purpose, String email, String ip) {
        String key = key(purpose, email);
        // 先占住冷却（同一邮箱同一用途同时点两次只发一封）；这次没发出去就取消，马上可以再发
        long wait = store.startCooldown(key, Duration.ofSeconds(properties.getCodeCooldownSeconds()));
        if (wait > 0) {
            throw new BusinessException(ErrorCode.ACCOUNT_RATE_LIMITED,
                    "验证码已经发了，" + (wait + 999) / 1000 + " 秒后可以重发");
        }
        boolean saved = false;
        try {
            if (!counter.tryAcquire("code-email:" + email, properties.getCodesPerEmailPerDay(), DAY)) {
                throw new BusinessException(ErrorCode.ACCOUNT_RATE_LIMITED, "这个邮箱今天收到的验证码太多了，明天再试");
            }
            if (!counter.tryAcquire("code-ip:" + ip, properties.getCodesPerIpPerDay(), DAY)) {
                throw new BusinessException(ErrorCode.ACCOUNT_RATE_LIMITED, "操作太频繁，明天再试");
            }
            if (!counter.tryAcquire("code-all", properties.getMailsPerDay(), DAY)) {
                log.warn("今天发出的邮件已经到上限 {} 封", properties.getMailsPerDay());
                throw new BusinessException(ErrorCode.ACCOUNT_RATE_LIMITED, "今天发出的邮件太多了，明天再试");
            }
            String code = String.format("%06d", random.nextInt(1_000_000));
            try {
                mailer.send(email, CodeMail.of(purpose, code, properties.getCodeTtlMinutes(),
                        properties.getMail().getSiteUrl()));
            } catch (RuntimeException e) {
                log.error("给 {} 发验证码失败", Emails.mask(email), e);
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "邮件没发出去，稍后再试");
            }
            store.save(key, hash(code), Duration.ofMinutes(properties.getCodeTtlMinutes()));
            saved = true;
        } finally {
            if (!saved) {
                cancelCooldown(key);
            }
        }
    }

    /**
     * 核对验证码，对了就作废；不对、过期、试太多次都抛异常
     */
    public void verify(Purpose purpose, String email, String code) {
        String value = StringUtils.trimToEmpty(code);
        switch (store.check(key(purpose, email), hash(value), properties.getCodeMaxAttempts())) {
            case MATCHED -> {
            }
            case WRONG -> throw new BusinessException(ErrorCode.PARAMS_ERROR, "验证码不对");
            case MISSING -> throw new BusinessException(ErrorCode.PARAMS_ERROR, "验证码已失效，请重新获取");
        }
    }

    /**
     * 取消冷却失败（Redis 这时多半也连不上）不盖掉原来的错误，冷却到时自己过期
     */
    private void cancelCooldown(String key) {
        try {
            store.cancelCooldown(key);
        } catch (RuntimeException e) {
            log.warn("取消验证码冷却失败：{}", e.toString());
        }
    }

    private static String key(Purpose purpose, String email) {
        return purpose.name() + ":" + email;
    }

    private static byte[] hash(String code) {
        return ProofOfWork.sha256("email-code:" + code);
    }
}
