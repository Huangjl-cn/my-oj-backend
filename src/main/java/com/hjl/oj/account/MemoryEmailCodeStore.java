package com.hjl.oj.account;

import java.security.MessageDigest;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 内存里的验证码：开发和测试用（单实例，重启后要重新获取）。线上用 {@link RedisEmailCodeStore}
 */
public class MemoryEmailCodeStore implements EmailCodeStore {

    private final LongSupplier clock;

    private final Map<String, Entry> codes = new ConcurrentHashMap<>();

    private final Map<String, Long> cooldownUntil = new ConcurrentHashMap<>();

    private static final class Entry {
        private final byte[] hash;
        private final long expiresAt;
        private int attempts;

        private Entry(byte[] hash, long expiresAt) {
            this.hash = hash;
            this.expiresAt = expiresAt;
        }
    }

    public MemoryEmailCodeStore() {
        this(System::currentTimeMillis);
    }

    public MemoryEmailCodeStore(LongSupplier clock) {
        this.clock = clock;
    }

    @Override
    public long startCooldown(String key, Duration cooldown) {
        long now = clock.getAsLong();
        long[] wait = {0};
        cooldownUntil.compute(key, (k, until) -> {
            if (until != null && until > now) {
                wait[0] = until - now;
                return until;
            }
            return now + cooldown.toMillis();
        });
        return wait[0];
    }

    @Override
    public void cancelCooldown(String key) {
        cooldownUntil.remove(key);
    }

    @Override
    public void save(String key, byte[] hash, Duration ttl) {
        long now = clock.getAsLong();
        codes.put(key, new Entry(hash, now + ttl.toMillis()));
        codes.values().removeIf(entry -> now > entry.expiresAt);
        cooldownUntil.values().removeIf(until -> until <= now);
    }

    @Override
    public Check check(String key, byte[] hash, int maxAttempts) {
        long now = clock.getAsLong();
        Check[] result = {Check.MISSING};
        codes.computeIfPresent(key, (k, entry) -> {
            if (now > entry.expiresAt || entry.attempts >= maxAttempts) {
                return null;
            }
            if (MessageDigest.isEqual(entry.hash, hash)) {
                result[0] = Check.MATCHED;
                return null;
            }
            result[0] = Check.WRONG;
            entry.attempts++;
            return entry.attempts >= maxAttempts ? null : entry;
        });
        return result[0];
    }
}
