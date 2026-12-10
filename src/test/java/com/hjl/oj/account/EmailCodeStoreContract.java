package com.hjl.oj.account;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证码存储的规则：内存版（开发、测试）和 Redis 版（线上）跑同一套
 */
abstract class EmailCodeStoreContract {

    protected static final int MAX = 5;

    protected final AtomicLong now = new AtomicLong(1_700_000_000_000L);

    protected final String prefix = "test-" + UUID.randomUUID().toString().substring(0, 8) + ":";

    private static final byte[] RIGHT = ProofOfWork.sha256("email-code:123456");

    private static final byte[] WRONG = ProofOfWork.sha256("email-code:654321");

    private static final Duration TEN_MINUTES = Duration.ofMinutes(10);

    protected abstract EmailCodeStore store();

    /**
     * 让时间过去：内存版拨时钟，Redis 版还要真等（过期时间是 Redis 自己算的）
     */
    protected abstract void passTime(long millis);

    @Test
    void theRightCodeWorksOnce() {
        EmailCodeStore store = store();
        String key = prefix + "REGISTER:a@qq.com";
        store.save(key, RIGHT, TEN_MINUTES);
        assertEquals(EmailCodeStore.Check.MATCHED, store.check(key, RIGHT, MAX));
        assertEquals(EmailCodeStore.Check.MISSING, store.check(key, RIGHT, MAX));
    }

    @Test
    void wrongTriesUseUpTheCode() {
        EmailCodeStore store = store();
        String key = prefix + "RESET:a@qq.com";
        store.save(key, RIGHT, TEN_MINUTES);
        for (int i = 0; i < MAX; i++) {
            assertEquals(EmailCodeStore.Check.WRONG, store.check(key, WRONG, MAX));
        }
        assertEquals(EmailCodeStore.Check.MISSING, store.check(key, RIGHT, MAX));
    }

    @Test
    void aNewCodeReplacesTheOldOneAndItsTries() {
        EmailCodeStore store = store();
        String key = prefix + "BIND:a@qq.com";
        store.save(key, WRONG, TEN_MINUTES);
        for (int i = 0; i < MAX - 1; i++) {
            assertEquals(EmailCodeStore.Check.WRONG, store.check(key, RIGHT, MAX));
        }
        store.save(key, RIGHT, TEN_MINUTES);
        assertEquals(EmailCodeStore.Check.WRONG, store.check(key, WRONG, MAX));
        assertEquals(EmailCodeStore.Check.MATCHED, store.check(key, RIGHT, MAX));
    }

    @Test
    void codesExpire() {
        EmailCodeStore store = store();
        String key = prefix + "REGISTER:b@qq.com";
        store.save(key, RIGHT, Duration.ofMillis(200));
        passTime(400);
        assertEquals(EmailCodeStore.Check.MISSING, store.check(key, RIGHT, MAX));
    }

    @Test
    void keysDoNotMix() {
        EmailCodeStore store = store();
        store.save(prefix + "REGISTER:c@qq.com", RIGHT, TEN_MINUTES);
        assertEquals(EmailCodeStore.Check.MISSING, store.check(prefix + "RESET:c@qq.com", RIGHT, MAX));
        assertEquals(EmailCodeStore.Check.MISSING, store.check(prefix + "REGISTER:d@qq.com", RIGHT, MAX));
    }

    @Test
    void cooldownSaysHowLongToWaitAndCanBeCancelled() {
        EmailCodeStore store = store();
        String key = prefix + "REGISTER:e@qq.com";
        Duration minute = Duration.ofSeconds(60);
        assertEquals(0, store.startCooldown(key, minute));
        long wait = store.startCooldown(key, minute);
        assertTrue(wait > 55_000 && wait <= 60_000, "wait=" + wait);
        store.cancelCooldown(key);
        assertEquals(0, store.startCooldown(key, minute));
    }

    @Test
    void cooldownEnds() {
        EmailCodeStore store = store();
        String key = prefix + "REGISTER:f@qq.com";
        assertEquals(0, store.startCooldown(key, Duration.ofMillis(200)));
        passTime(400);
        assertEquals(0, store.startCooldown(key, Duration.ofMillis(200)));
    }
}
