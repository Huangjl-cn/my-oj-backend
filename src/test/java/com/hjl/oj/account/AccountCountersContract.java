package com.hjl.oj.account;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 账号计数的规则：内存版（开发、测试）和 Redis 版（线上）跑同一套
 */
abstract class AccountCountersContract {

    protected final AtomicLong now = new AtomicLong(1_700_000_000_000L);

    /**
     * 键带随机前缀：连真 Redis 时不和别的测试、别的数据混
     */
    protected final String prefix = "test-" + UUID.randomUUID().toString().substring(0, 8) + ":";

    protected abstract AccountCounters counters();

    @Test
    void tryAcquireStopsAtTheLimitUntilTheWindowPasses() {
        AccountCounters counters = counters();
        Duration minute = Duration.ofMinutes(1);
        String key = prefix + "send";
        assertTrue(counters.tryAcquire(key, 2, minute));
        assertTrue(counters.tryAcquire(key, 2, minute));
        assertFalse(counters.tryAcquire(key, 2, minute));
        assertEquals(2, counters.count(key, minute));
        now.addAndGet(60_000);
        assertEquals(0, counters.count(key, minute));
        assertTrue(counters.tryAcquire(key, 2, minute));
    }

    @Test
    void theWindowSlides() {
        AccountCounters counters = counters();
        Duration minute = Duration.ofMinutes(1);
        String key = prefix + "slide";
        counters.record(key, minute, 10);
        now.addAndGet(30_000);
        counters.record(key, minute, 10);
        now.addAndGet(29_999);
        assertEquals(2, counters.count(key, minute));
        now.addAndGet(1);
        assertEquals(1, counters.count(key, minute), "刚好满一个时间窗的那次不算");
        now.addAndGet(30_000);
        assertEquals(0, counters.count(key, minute));
    }

    @Test
    void recordKeepsOnlyTheLatestFew() {
        AccountCounters counters = counters();
        Duration window = Duration.ofMinutes(15);
        String key = prefix + "login-account:x";
        for (int i = 0; i < 50; i++) {
            counters.record(key, window, 5);
            now.addAndGet(1);
        }
        assertEquals(5, counters.count(key, window));
    }

    @Test
    void twoRecordsInTheSameMillisecondBothCount() {
        AccountCounters counters = counters();
        Duration window = Duration.ofMinutes(15);
        String key = prefix + "same-ms";
        counters.record(key, window, 10);
        counters.record(key, window, 10);
        assertEquals(2, counters.count(key, window));
    }

    @Test
    void keysAreCountedSeparatelyAndCanBeCleared() {
        AccountCounters counters = counters();
        Duration window = Duration.ofMinutes(15);
        counters.record(prefix + "a", window, 10);
        counters.record(prefix + "a", window, 10);
        counters.record(prefix + "b", window, 10);
        assertEquals(2, counters.count(prefix + "a", window));
        assertEquals(1, counters.count(prefix + "b", window));
        counters.clear(prefix + "a");
        assertEquals(0, counters.count(prefix + "a", window));
        assertEquals(1, counters.count(prefix + "b", window));
        assertEquals(0, counters.count(prefix + "never", window));
    }
}
