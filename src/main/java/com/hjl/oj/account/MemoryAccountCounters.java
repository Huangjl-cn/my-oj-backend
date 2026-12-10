package com.hjl.oj.account;

import java.time.Duration;
import java.util.function.LongSupplier;

/**
 * 内存里的账号计数：开发和测试用（单实例，重启清零）。线上用 {@link RedisAccountCounters}
 */
public class MemoryAccountCounters implements AccountCounters {

    private final AttemptCounter counter;

    public MemoryAccountCounters() {
        this(System::currentTimeMillis);
    }

    public MemoryAccountCounters(LongSupplier clock) {
        this.counter = new AttemptCounter(clock);
    }

    @Override
    public int count(String key, Duration window) {
        return counter.count(key, window);
    }

    @Override
    public void record(String key, Duration window, int keepAtMost) {
        counter.record(key, keepAtMost);
    }

    @Override
    public boolean tryAcquire(String key, int limit, Duration window) {
        return counter.tryAcquire(key, limit, window);
    }

    @Override
    public void clear(String key) {
        counter.clear(key);
    }
}
