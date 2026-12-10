package com.hjl.oj.account;

import java.time.Duration;

/**
 * 账号安全用的计数：按键记下每次的时间，只数时间窗以内的。键自带前缀区分用途，
 * 比如 code-email:a@qq.com、register-ip:1.2.3.4、login-account:alice。
 *
 * <p>线上存 Redis（{@link RedisAccountCounters}，发版不清零），开发和测试存内存（{@link MemoryAccountCounters}），
 * 见 {@link AccountConfig}。同一个键每次都用同一个时间窗。
 */
public interface AccountCounters {

    /**
     * 时间窗内记了几次
     */
    int count(String key, Duration window);

    /**
     * 记一次；只留最近的 keepAtMost 条（只关心到没到阈值的计数，留到阈值就够了，乱填的键也占不了多少地方）
     */
    void record(String key, Duration window, int keepAtMost);

    /**
     * 时间窗内还没到上限就记一次、返回 true；到了返回 false，不记
     */
    boolean tryAcquire(String key, int limit, Duration window);

    /**
     * 清零（比如登录成功后清掉这个账号的失败次数）
     */
    void clear(String key);
}
