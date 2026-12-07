package com.hjl.oj.chat;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatRateLimiterTest {

    private final AtomicLong now = new AtomicLong(1_000_000);

    private final ChatRateLimiter limiter = new ChatRateLimiter(now::get);

    @Test
    void allowsUpToTheLimitInAMinute() {
        for (int i = 0; i < 3; i++) {
            assertTrue(limiter.tryAcquire(1, 3));
        }
        assertFalse(limiter.tryAcquire(1, 3));
        // 别人不受影响
        assertTrue(limiter.tryAcquire(2, 3));
    }

    @Test
    void oldSendsLeaveTheWindow() {
        assertTrue(limiter.tryAcquire(1, 1));
        now.addAndGet(59_000);
        assertFalse(limiter.tryAcquire(1, 1));
        now.addAndGet(1_000);
        assertTrue(limiter.tryAcquire(1, 1));
    }

    @Test
    void sweepForgetsQuietUsers() {
        limiter.tryAcquire(1, 5);
        limiter.tryAcquire(2, 5);
        now.addAndGet(61_000);
        limiter.tryAcquire(2, 5);
        limiter.sweep(now.get());
        assertEquals(1, limiter.trackedUsers());
    }
}
