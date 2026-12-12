package com.hjl.oj.cleanup;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 每天清理一次旧数据（见 {@link DataCleaner}）。定时任务和判题调度共用一个线程，所以放到单独的虚拟线程里做，同一时间只跑一个
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "data-cleanup", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DataCleanupJob {

    private final DataCleaner cleaner;

    private final AtomicBoolean running = new AtomicBoolean();

    public DataCleanupJob(DataCleaner cleaner) {
        this.cleaner = cleaner;
    }

    @Scheduled(cron = "${data-cleanup.cron:0 45 4 * * *}")
    public void schedule() {
        start();
    }

    /**
     * 开始清理；已经在清理时返回 false
     */
    boolean start() {
        if (!running.compareAndSet(false, true)) {
            return false;
        }
        Thread.ofVirtual().name("data-cleanup").start(() -> {
            try {
                cleaner.run(new Date());
            } catch (RuntimeException e) {
                log.error("清理旧数据失败", e);
            } finally {
                running.set(false);
            }
        });
        return true;
    }
}
