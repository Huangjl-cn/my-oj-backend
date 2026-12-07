package com.hjl.oj.chat;

import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

/**
 * 每人每分钟最多发几条：在内存里记最近一分钟的发送时间（单实例内生效，重启清零）。
 * 消息和表情回应分开计数（kind）
 */
@Component
public class ChatRateLimiter {

    private static final long WINDOW_MILLIS = 60_000;

    private static final int SWEEP_EVERY = 1000;

    public static final String MESSAGE = "message";

    public static final String REACTION = "reaction";

    private final Map<Key, ArrayDeque<Long>> recent = new ConcurrentHashMap<>();

    private final AtomicInteger calls = new AtomicInteger();

    private final LongSupplier clock;

    public ChatRateLimiter() {
        this(System::currentTimeMillis);
    }

    ChatRateLimiter(LongSupplier clock) {
        this.clock = clock;
    }

    /**
     * 还没到上限就记一次并返回 true；到了上限返回 false，不记
     */
    public boolean tryAcquire(long userId, int perMinute) {
        return tryAcquire(MESSAGE, userId, perMinute);
    }

    /**
     * 同上，按 kind 分开计数
     */
    public boolean tryAcquire(String kind, long userId, int perMinute) {
        long now = clock.getAsLong();
        boolean[] allowed = {false};
        recent.compute(new Key(kind, userId), (id, times) -> {
            ArrayDeque<Long> queue = times == null ? new ArrayDeque<>() : times;
            dropOld(queue, now);
            if (queue.size() < perMinute) {
                queue.addLast(now);
                allowed[0] = true;
            }
            return queue.isEmpty() ? null : queue;
        });
        if (calls.incrementAndGet() % SWEEP_EVERY == 0) {
            sweep(now);
        }
        return allowed[0];
    }

    /**
     * 一分钟内没发过消息的人不再占内存
     */
    void sweep(long now) {
        for (Key key : recent.keySet()) {
            recent.computeIfPresent(key, (id, queue) -> {
                dropOld(queue, now);
                return queue.isEmpty() ? null : queue;
            });
        }
    }

    int trackedUsers() {
        return recent.size();
    }

    private static void dropOld(ArrayDeque<Long> queue, long now) {
        while (!queue.isEmpty() && now - queue.peekFirst() >= WINDOW_MILLIS) {
            queue.pollFirst();
        }
    }

    private record Key(String kind, long userId) {
    }
}
