package com.hjl.oj.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 判题任务执行器配置。
 *
 * <p>用平台线程，不用虚拟线程：判题线程大部分时间阻塞在等沙箱的 HTTP 响应上（最长几分钟），
 * JDK 21 的 HttpURLConnection 里有 synchronized，虚拟线程在里面阻塞会占住载体线程；
 * 线上只有 2 核、载体线程也只有 2 个，两个判题就能把推送、在线状态这些虚拟线程上的活全卡住。
 * 同时在判的数量由 SandboxSlots 的名额控制，线程数和名额一样就够。
 */
@Configuration
public class JudgeExecutorConfig {

    @Bean(name = "judgeExecutor", destroyMethod = "shutdownNow")
    public ExecutorService judgeExecutor(@Value("${judge.queue.concurrency:2}") int concurrency) {
        return Executors.newFixedThreadPool(Math.max(1, concurrency),
                Thread.ofPlatform().name("judge-", 0).daemon(true).factory());
    }
}
