package com.hjl.oj.judge.queue;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SandboxSlotsTest {

    @Test
    void slotsAreLimitedAndReleaseNotifiesListeners() {
        SandboxSlots slots = new SandboxSlots(2);
        AtomicInteger notified = new AtomicInteger();
        slots.onRelease(notified::incrementAndGet);

        assertTrue(slots.tryAcquire());
        assertTrue(slots.tryAcquire());
        assertFalse(slots.tryAcquire());

        slots.release();
        assertEquals(1, notified.get());
        // 没用上的名额悄悄还回去，不叫醒调度器
        assertTrue(slots.tryAcquire());
        slots.releaseUnused();
        assertEquals(1, notified.get());
        assertEquals(1, slots.available());
    }

    @Test
    void aWaitingStandardRunIsServedBeforeTheDispatcherGrabsTheSlotAgain() throws Exception {
        SandboxSlots slots = new SandboxSlots(1);
        assertTrue(slots.tryAcquire());
        CountDownLatch acquired = new CountDownLatch(1);
        Thread waiter = Thread.ofPlatform().start(() -> {
            try {
                slots.acquire();
                acquired.countDown();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        // 等它排上队
        for (int i = 0; i < 100 && !hasQueuedThread(slots); i++) {
            Thread.sleep(10);
        }

        slots.release();
        // 公平：名额先给排着队的，调度器这时抢不到
        assertTrue(acquired.await(2, TimeUnit.SECONDS));
        assertFalse(slots.tryAcquire());
        waiter.join();
    }

    private static boolean hasQueuedThread(SandboxSlots slots) throws Exception {
        java.lang.reflect.Field field = SandboxSlots.class.getDeclaredField("permits");
        field.setAccessible(true);
        return ((java.util.concurrent.Semaphore) field.get(slots)).hasQueuedThreads();
    }
}
