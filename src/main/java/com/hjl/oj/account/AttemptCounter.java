package com.hjl.oj.account;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

/**
 * 按键计数：记下每次的时间，只数时间窗以内的（单实例内存里，重启清零）。
 * 直接用它的是按分钟算的限制（提交、下载出错用例），发版最多多放一分钟；
 * 账号安全的计数（发信、注册、登录失败）要跨发版保留，走 {@link AccountCounters}（线上在 Redis，内存版也基于本类）
 */
@Component
public class AttemptCounter {

    /**
     * 最长的时间窗；清理时比它还旧的一律去掉
     */
    private static final long MAX_WINDOW_MILLIS = Duration.ofDays(1).toMillis();

    private static final int SWEEP_EVERY = 1000;

    private final Map<String, ArrayDeque<Long>> times = new ConcurrentHashMap<>();

    private final AtomicInteger calls = new AtomicInteger();

    private final LongSupplier clock;

    @Autowired
    public AttemptCounter() {
        this(System::currentTimeMillis);
    }

    AttemptCounter(LongSupplier clock) {
        this.clock = clock;
    }

    /**
     * 时间窗内记了几次
     */
    public int count(String key, Duration window) {
        long now = clock.getAsLong();
        ArrayDeque<Long> queue = times.get(key);
        if (queue == null) {
            return 0;
        }
        synchronized (queue) {
            return (int) queue.stream().filter(time -> now - time < window.toMillis()).count();
        }
    }

    /**
     * 记一次
     */
    public void record(String key) {
        record(key, Integer.MAX_VALUE);
    }

    /**
     * 记一次，只留最近的 keepAtMost 条
     */
    public void record(String key, int keepAtMost) {
        long now = clock.getAsLong();
        times.compute(key, (k, queue) -> {
            ArrayDeque<Long> list = queue == null ? new ArrayDeque<>() : queue;
            synchronized (list) {
                dropOld(list, now);
                list.addLast(now);
                while (list.size() > Math.max(1, keepAtMost)) {
                    list.pollFirst();
                }
            }
            return list;
        });
        maybeSweep(now);
    }

    /**
     * 时间窗内还没到上限就记一次、返回 true；到了返回 false，不记
     */
    public boolean tryAcquire(String key, int limit, Duration window) {
        long now = clock.getAsLong();
        boolean[] allowed = {false};
        times.compute(key, (k, queue) -> {
            ArrayDeque<Long> list = queue == null ? new ArrayDeque<>() : queue;
            synchronized (list) {
                dropOld(list, now);
                long recent = list.stream().filter(time -> now - time < window.toMillis()).count();
                if (recent < limit) {
                    list.addLast(now);
                    allowed[0] = true;
                }
                return list.isEmpty() ? null : list;
            }
        });
        maybeSweep(now);
        return allowed[0];
    }

    /**
     * 清零（比如登录成功后清掉这个账号的失败次数）
     */
    public void clear(String key) {
        times.remove(key);
    }

    int trackedKeys() {
        return times.size();
    }

    void sweep() {
        long now = clock.getAsLong();
        for (String key : times.keySet()) {
            times.computeIfPresent(key, (k, list) -> {
                synchronized (list) {
                    dropOld(list, now);
                    return list.isEmpty() ? null : list;
                }
            });
        }
    }

    private void maybeSweep(long now) {
        if (calls.incrementAndGet() % SWEEP_EVERY == 0) {
            sweep();
        }
    }

    private static void dropOld(ArrayDeque<Long> list, long now) {
        while (!list.isEmpty() && now - list.peekFirst() >= MAX_WINDOW_MILLIS) {
            list.pollFirst();
        }
    }
}
