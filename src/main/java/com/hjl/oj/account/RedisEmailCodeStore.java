package com.hjl.oj.account;

import cn.hutool.core.util.HexUtil;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Redis 里的验证码（线上用，发版后验证码照样能用）：
 * oj:code:{用途}:{邮箱} 是哈希（h：验证码哈希的十六进制，n：试错次数），过期时间就是验证码的有效期；
 * oj:code-cooldown:{用途}:{邮箱} 是冷却（SET NX PX，存在就是还在冷却）。核对在 Lua 里一次做完
 */
public class RedisEmailCodeStore implements EmailCodeStore {

    static final String CODE_PREFIX = "oj:code:";

    static final String COOLDOWN_PREFIX = "oj:code-cooldown:";

    /**
     * 参数：哈希、有效期（毫秒）。换掉原来的验证码
     */
    private static final RedisScript<Long> SAVE = RedisScript.of("""
            redis.call('DEL', KEYS[1])
            redis.call('HSET', KEYS[1], 'h', ARGV[1], 'n', 0)
            redis.call('PEXPIRE', KEYS[1], ARGV[2])
            return 1
            """, Long.class);

    /**
     * 参数：哈希、最多试几次。返回 1 对了（作废）、2 不对（试错次数加一，到上限作废）、0 没有或已试满。
     * 比的是验证码的哈希，而且最多试 5 次，字符串比较的耗时差异没有用处
     */
    private static final RedisScript<Long> CHECK = RedisScript.of("""
            local h = redis.call('HGET', KEYS[1], 'h')
            if not h then
              return 0
            end
            local max = tonumber(ARGV[2])
            if tonumber(redis.call('HGET', KEYS[1], 'n') or '0') >= max then
              redis.call('DEL', KEYS[1])
              return 0
            end
            if h == ARGV[1] then
              redis.call('DEL', KEYS[1])
              return 1
            end
            if redis.call('HINCRBY', KEYS[1], 'n', 1) >= max then
              redis.call('DEL', KEYS[1])
            end
            return 2
            """, Long.class);

    private final StringRedisTemplate redis;

    public RedisEmailCodeStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public long startCooldown(String key, Duration cooldown) {
        String cooldownKey = COOLDOWN_PREFIX + key;
        return RedisCalls.call(() -> {
            if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(cooldownKey, "1", cooldown))) {
                return 0L;
            }
            Long left = redis.getExpire(cooldownKey, TimeUnit.MILLISECONDS);
            // 刚好在这两步之间过期了：算还要等 1 毫秒（页面上是「1 秒后」）
            return left == null || left <= 0 ? 1L : left;
        });
    }

    @Override
    public void cancelCooldown(String key) {
        RedisCalls.run(() -> redis.delete(COOLDOWN_PREFIX + key));
    }

    @Override
    public void save(String key, byte[] hash, Duration ttl) {
        RedisCalls.call(() -> redis.execute(SAVE, List.of(CODE_PREFIX + key), HexUtil.encodeHexStr(hash),
                String.valueOf(ttl.toMillis())));
    }

    @Override
    public Check check(String key, byte[] hash, int maxAttempts) {
        Long result = RedisCalls.call(() -> redis.execute(CHECK, List.of(CODE_PREFIX + key),
                HexUtil.encodeHexStr(hash), String.valueOf(maxAttempts)));
        if (result == null || result == 0L) {
            return Check.MISSING;
        }
        return result == 1L ? Check.MATCHED : Check.WRONG;
    }
}
