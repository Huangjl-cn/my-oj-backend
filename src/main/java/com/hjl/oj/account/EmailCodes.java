package com.hjl.oj.account;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 邮箱验证码：6 位数字，10 分钟有效，最多试 5 次，用过就作废。只存在内存里（重启后要重新获取），只存哈希。
 * 发之前查频率：同一邮箱同一用途 60 秒一次、一个邮箱一天 10 封、一个 IP 一天 20 封、全站一天 200 封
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

    private final AttemptCounter counter;

    private final LongSupplier clock;

    private final SecureRandom random = new SecureRandom();

    private final Map<String, Entry> codes = new ConcurrentHashMap<>();

    private static final class Entry {
        private final byte[] hash;
        private final long sentAt;
        private final long expiresAt;
        private int attempts;

        private Entry(byte[] hash, long sentAt, long expiresAt) {
            this.hash = hash;
            this.sentAt = sentAt;
            this.expiresAt = expiresAt;
        }
    }

    @Autowired
    public EmailCodes(AccountProperties properties, AccountMailer mailer, AttemptCounter counter) {
        this(properties, mailer, counter, System::currentTimeMillis);
    }

    EmailCodes(AccountProperties properties, AccountMailer mailer, AttemptCounter counter, LongSupplier clock) {
        this.properties = properties;
        this.mailer = mailer;
        this.counter = counter;
        this.clock = clock;
    }

    /**
     * 发一封验证码。email 要先 {@link Emails#normalize} 过
     */
    public void send(Purpose purpose, String email, String ip) {
        long now = clock.getAsLong();
        String key = key(purpose, email);
        Entry last = codes.get(key);
        long cooldown = properties.getCodeCooldownSeconds() * 1000L;
        if (last != null && now - last.sentAt < cooldown) {
            long wait = (cooldown - (now - last.sentAt) + 999) / 1000;
            throw new BusinessException(ErrorCode.ACCOUNT_RATE_LIMITED, "验证码已经发了，" + wait + " 秒后可以重发");
        }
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
        long ttl = Duration.ofMinutes(properties.getCodeTtlMinutes()).toMillis();
        codes.put(key, new Entry(hash(code), now, now + ttl));
        sweep(now);
    }

    /**
     * 核对验证码，对了就作废；不对、过期、试太多次都抛异常
     */
    public void verify(Purpose purpose, String email, String code) {
        long now = clock.getAsLong();
        String key = key(purpose, email);
        String value = StringUtils.trimToEmpty(code);
        boolean[] matched = {false};
        boolean[] known = {false};
        codes.computeIfPresent(key, (k, entry) -> {
            if (now > entry.expiresAt || entry.attempts >= properties.getCodeMaxAttempts()) {
                return null;
            }
            known[0] = true;
            if (MessageDigest.isEqual(entry.hash, hash(value))) {
                matched[0] = true;
                return null;
            }
            entry.attempts++;
            return entry.attempts >= properties.getCodeMaxAttempts() ? null : entry;
        });
        if (!known[0]) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "验证码已失效，请重新获取");
        }
        if (!matched[0]) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "验证码不对");
        }
    }

    int pending() {
        return codes.size();
    }

    private void sweep(long now) {
        codes.values().removeIf(entry -> now > entry.expiresAt);
    }

    private static String key(Purpose purpose, String email) {
        return purpose.name() + ":" + email;
    }

    private static byte[] hash(String code) {
        return ProofOfWork.sha256("email-code:" + code);
    }
}
