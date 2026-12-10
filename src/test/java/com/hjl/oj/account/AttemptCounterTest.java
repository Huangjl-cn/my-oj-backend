package com.hjl.oj.account;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttemptCounterTest {

    private final AtomicLong now = new AtomicLong(1_000_000);

    private final AttemptCounter counter = new AttemptCounter(now::get);

    @Test
    void tryAcquireStopsAtTheLimitUntilTheWindowPasses() {
        Duration minute = Duration.ofMinutes(1);
        assertTrue(counter.tryAcquire("k", 2, minute));
        assertTrue(counter.tryAcquire("k", 2, minute));
        assertFalse(counter.tryAcquire("k", 2, minute));
        assertEquals(2, counter.count("k", minute));
        now.addAndGet(60_000);
        assertEquals(0, counter.count("k", minute));
        assertTrue(counter.tryAcquire("k", 2, minute));
    }

    @Test
    void keysAreCountedSeparatelyAndCanBeCleared() {
        Duration window = Duration.ofMinutes(15);
        counter.record("login-account:a");
        counter.record("login-account:a");
        counter.record("login-account:b");
        assertEquals(2, counter.count("login-account:a", window));
        assertEquals(1, counter.count("login-account:b", window));
        counter.clear("login-account:a");
        assertEquals(0, counter.count("login-account:a", window));
        assertEquals(0, counter.count("never", window));
    }

    @Test
    void recordCanKeepOnlyTheLatestFew() {
        Duration window = Duration.ofMinutes(15);
        for (int i = 0; i < 30; i++) {
            counter.record("login-account:x", 5);
        }
        assertEquals(5, counter.count("login-account:x", window));
        counter.record("plain");
        counter.record("plain");
        assertEquals(2, counter.count("plain", window));
    }

    @Test
    void sweepForgetsKeysOlderThanADay() {
        counter.record("old");
        now.addAndGet(Duration.ofDays(1).toMillis());
        counter.record("new");
        counter.sweep();
        assertEquals(1, counter.trackedKeys());
    }
}
