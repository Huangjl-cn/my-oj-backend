package com.hjl.oj.account;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;

/**
 * Redis 里的账号计数（线上用，发版不清零）：每个键一个有序集合 oj:rl:{键}，成员是每一次，分数是那一次的时间（毫秒）。
 * 记数和查上限在 Lua 里一次做完（滑动窗口，规则和 {@link AttemptCounter} 一样：只数 现在 - 时间 &lt; 时间窗 的）。
 * 过期时间设成时间窗，时间窗过去没有新的就整个键消失
 */
public class RedisAccountCounters implements AccountCounters {

    static final String PREFIX = "oj:rl:";

    /**
     * 参数：现在、时间窗、上限、这一次的成员。先去掉时间窗外的，没到上限就记一次
     */
    private static final RedisScript<Long> TRY_ACQUIRE = RedisScript.of("""
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now - window)
            if redis.call('ZCARD', KEYS[1]) < tonumber(ARGV[3]) then
              redis.call('ZADD', KEYS[1], now, ARGV[4])
              redis.call('PEXPIRE', KEYS[1], window)
              return 1
            end
            return 0
            """, Long.class);

    /**
     * 参数：现在、时间窗、最多留几条、这一次的成员。记一次，只留最近的几条
     */
    private static final RedisScript<Long> RECORD = RedisScript.of("""
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now - window)
            redis.call('ZADD', KEYS[1], now, ARGV[4])
            redis.call('ZREMRANGEBYRANK', KEYS[1], 0, -(tonumber(ARGV[3]) + 1))
            redis.call('PEXPIRE', KEYS[1], window)
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;

    private final LongSupplier clock;

    public RedisAccountCounters(StringRedisTemplate redis) {
        this(redis, System::currentTimeMillis);
    }

    RedisAccountCounters(StringRedisTemplate redis, LongSupplier clock) {
        this.redis = redis;
        this.clock = clock;
    }

    @Override
    public int count(String key, Duration window) {
        long now = clock.getAsLong();
        // 分数大于 现在 - 时间窗 的（开区间）
        Long count = RedisCalls.call(() -> redis.opsForZSet().count(PREFIX + key,
                Math.nextUp((double) (now - window.toMillis())), Double.POSITIVE_INFINITY));
        return count == null ? 0 : count.intValue();
    }

    @Override
    public void record(String key, Duration window, int keepAtMost) {
        long now = clock.getAsLong();
        RedisCalls.call(() -> redis.execute(RECORD, List.of(PREFIX + key), String.valueOf(now),
                String.valueOf(window.toMillis()), String.valueOf(Math.max(1, keepAtMost)), member(now)));
    }

    @Override
    public boolean tryAcquire(String key, int limit, Duration window) {
        long now = clock.getAsLong();
        Long allowed = RedisCalls.call(() -> redis.execute(TRY_ACQUIRE, List.of(PREFIX + key), String.valueOf(now),
                String.valueOf(window.toMillis()), String.valueOf(limit), member(now)));
        return allowed != null && allowed == 1L;
    }

    @Override
    public void clear(String key) {
        RedisCalls.run(() -> redis.delete(PREFIX + key));
    }

    /**
     * 同一毫秒里记两次也是两个成员
     */
    private static String member(long now) {
        return now + "-" + Long.toHexString(ThreadLocalRandom.current().nextLong());
    }
}
