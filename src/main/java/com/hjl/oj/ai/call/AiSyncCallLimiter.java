package com.hjl.oj.ai.call;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;

import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 全站同时进行的非流式 AI 调用的上限。
 *
 * <p>非流式调用（提交后反应、压缩上下文、旧的一次性提示接口）等模型回复一次几秒到几分钟。以前在请求线程里等，上限是为了
 * 不让一个班同时交题时占住上百个 Tomcat 线程；现在在虚拟线程里等（{@link AiWorkers}），上限只防止同一时刻几百个调用把堆和
 * 连接占满。拿不到名额时不等待：反应改用兜底话术，自动压缩这一轮先不压，用户主动点的压缩提示稍后再试。
 * 和 {@link AiCallGuard}（每个用户同一时间一个）是两回事，两个都要拿。
 *
 * <p>只在单实例内生效。
 */
public class AiSyncCallLimiter {

    private final Semaphore permits;

    private final int limit;

    public AiSyncCallLimiter(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit 必须大于 0");
        }
        this.limit = limit;
        this.permits = new Semaphore(limit);
    }

    /**
     * 拿一个名额，没有了返回空（不等待）
     */
    public Optional<Permit> tryAcquire() {
        return permits.tryAcquire() ? Optional.of(new Permit()) : Optional.empty();
    }

    /**
     * 拿一个名额
     *
     * @throws BusinessException 没有名额了（{@link ErrorCode#AI_OVERLOADED}）
     */
    public Permit acquire() {
        return tryAcquire().orElseThrow(() -> new BusinessException(ErrorCode.AI_OVERLOADED));
    }

    /**
     * 正在用的名额
     */
    public int inUse() {
        return limit - permits.availablePermits();
    }

    public int limit() {
        return limit;
    }

    /**
     * 名额，close 可重复调用
     */
    public final class Permit implements AutoCloseable {

        private final AtomicBoolean released = new AtomicBoolean(false);

        private Permit() {
        }

        @Override
        public void close() {
            if (released.compareAndSet(false, true)) {
                permits.release();
            }
        }
    }
}
