package com.hjl.oj.config;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class JudgeExecutorConfigTest {

    @Test
    void judgeExecutorUsesNamedPlatformThreads() throws Exception {
        JudgeExecutorConfig config = new JudgeExecutorConfig();

        // 判题线程长时间阻塞在等沙箱的响应上，不能占住虚拟线程的载体线程
        try (ExecutorService executor = config.judgeExecutor(2)) {
            assertFalse(executor.submit(() -> Thread.currentThread().isVirtual()).get());
            assertEquals("judge-", executor.submit(() -> Thread.currentThread().getName()).get().substring(0, 6));
        }
    }
}
