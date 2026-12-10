package com.hjl.oj.account;

import java.time.Duration;

/**
 * 邮箱验证码存在哪：验证码的哈希、试错次数，和「刚发过、等一会儿才能重发」的冷却。
 * 键是「用途:邮箱」。线上存 Redis（{@link RedisEmailCodeStore}，发版后验证码照样能用），
 * 开发和测试存内存（{@link MemoryEmailCodeStore}），见 {@link AccountConfig}
 */
public interface EmailCodeStore {

    /**
     * 核对的结果
     */
    enum Check {
        /**
         * 对了，验证码随即作废
         */
        MATCHED,
        /**
         * 不对，试错次数加一（到上限就作废）
         */
        WRONG,
        /**
         * 没有、过期了或者已经试满了
         */
        MISSING
    }

    /**
     * 开始冷却：没在冷却就开始、返回 0；还在冷却返回还要等多少毫秒（大于 0）
     */
    long startCooldown(String key, Duration cooldown);

    /**
     * 这次没发出去：取消冷却，马上可以再发
     */
    void cancelCooldown(String key);

    /**
     * 存一个新验证码（只存哈希），换掉这个键原来的
     */
    void save(String key, byte[] hash, Duration ttl);

    /**
     * 核对，见 {@link Check}
     */
    Check check(String key, byte[] hash, int maxAttempts);
}
