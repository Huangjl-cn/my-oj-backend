package com.hjl.oj.ai.call;

import org.springframework.beans.factory.DisposableBean;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 等模型回复的活放到虚拟线程里做，不占 Tomcat 的请求线程。
 *
 * <p>提示、提交后反应、压缩上下文以前在请求线程里同步等模型，一次几秒到几分钟，同时来几十个就占掉一大块请求线程
 * （一共 200 个），别的请求跟着排队；聊天、看答案开始流式回答之前的自动压缩也在请求线程里做。虚拟线程等 HTTP 响应时
 * 不占平台线程（模型走 JDK 的 HttpClient，不是有 synchronized 的 HttpURLConnection）。
 *
 * <p>每个任务一个虚拟线程，不排队；同时有多少个由调用方的名额管（{@link AiCallGuard}、{@link AiSyncCallLimiter}）。
 */
public class AiWorkers implements DisposableBean {

    private final Executor executor;

    public AiWorkers() {
        this(Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("ai-worker-", 0).factory()));
    }

    /**
     * 测试用：传 {@code Runnable::run} 就在调用的线程里直接做
     */
    public AiWorkers(Executor executor) {
        this.executor = executor;
    }

    public void execute(Runnable task) {
        executor.execute(task);
    }

    @Override
    public void destroy() {
        if (executor instanceof ExecutorService service) {
            service.shutdown();
        }
    }
}
