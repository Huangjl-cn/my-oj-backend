package com.hjl.oj.judge.queue;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.ThrowUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * 同时在用沙箱的名额：判题和标程运行共用（judge.queue.concurrency 个）。
 *
 * <p>沙箱和后端在同一台 2 核的机器上，每个在跑的请求就是一个用户代码容器：名额决定了 CPU 怎么分、
 * 容器内存最多一起占多少。按先来后到发放（公平信号量），标程运行不会被源源不断的判题饿死。
 * 归还名额时通知监听者（判题调度器借此立刻派下一个，不等下一轮轮询）。
 */
@Component
@Slf4j
public class SandboxSlots {

    private final int capacity;

    private final Semaphore permits;

    private final List<Runnable> releaseListeners = new CopyOnWriteArrayList<>();

    public SandboxSlots(@Value("${judge.queue.concurrency:2}") int capacity) {
        ThrowUtils.throwIf(capacity <= 0, ErrorCode.SYSTEM_ERROR, "judge.queue.concurrency 必须 > 0");
        this.capacity = capacity;
        this.permits = new Semaphore(capacity, true);
    }

    /**
     * 有空名额就占一个，没有立刻返回 false；有人在排队等名额时也返回 false（tryAcquire(0, …) 遵守公平顺序）
     */
    public boolean tryAcquire() {
        try {
            return permits.tryAcquire(0, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * 等到有名额为止（标程运行在自己的线程里用）
     */
    public void acquire() throws InterruptedException {
        permits.acquire();
    }

    public void release() {
        permits.release();
        for (Runnable listener : releaseListeners) {
            try {
                listener.run();
            } catch (RuntimeException e) {
                log.warn("名额归还的通知出错", e);
            }
        }
    }

    /**
     * 归还一个没用上的名额（例如占了名额才发现队列是空的），不通知监听者：
     * 否则调度器会被自己叫醒、再去查空队列，空转起来
     */
    public void releaseUnused() {
        permits.release();
    }

    public void onRelease(Runnable listener) {
        releaseListeners.add(listener);
    }

    public int capacity() {
        return capacity;
    }

    public int available() {
        return permits.availablePermits();
    }
}
