package com.hjl.oj.judge.queue;

import cn.hutool.json.JSONUtil;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.judge.JudgeOutcome;
import com.hjl.oj.judge.JudgeService;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.enums.JudgeInfoMessageEnum;
import com.hjl.oj.service.QuestionSubmitService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 判题任务调度器：question_submit 表即队列（status=WAITING 的记录按 id 升序即提交顺序），
 * 有空名额就派发，削峰填谷。
 *
 * <ul>
 *   <li><b>什么时候派</b>：一个专门的线程，在有新提交（事务提交后）、有名额空出来（判完一个、标程运行跑完一批）时
 *   立刻派；另外每 judge.queue.poll-interval-ms 查一次兜底（多实例、通知丢了、进程重启后遗留的 WAITING）。</li>
 *   <li><b>怎么派</b>：在调度线程里领取（WAITING → RUNNING，派发次数加一，一条条件 SQL），再交给判题线程，
 *   同一条不会派两次；名额由 {@link SandboxSlots} 控制，和标程运行共用。</li>
 *   <li><b>沙箱出问题</b>：判题线程把提交退回排队（{@link JudgeOutcome#REQUEUED}），这里暂停派发 2 秒。
 *   暂停过后先探活（沙箱的 /health），连不上就每 2 秒再探，不领取提交；连上了先只派一个试试，
 *   还不行就暂停 4、8……最多 60 秒；派了 judge.queue.max-attempts 次还没结果的判系统错误。
 *   沙箱重启时排队的提交只是等一会儿，不会被判坏：只有出事那一刻正在判的提交用掉一次机会，
 *   不会拿排在最前面的提交一次次去试、把它的机会耗光。为此：判题线程退回提交之前先通知这里暂停
 *   （{@link SandboxFailedEvent}）；出事之前就派出去的判题判成了，不算沙箱恢复（见 failureCount）。</li>
 *   <li><b>判题卡死</b>：{@link #recoverStaleRunningSubmissions()} 把 RUNNING 太久的提交（进程中断遗留，
 *   或者判它会把后端弄挂）重新排队；派满次数的判系统错误，不再无限重判。</li>
 *   <li><b>进度</b>：每轮派完把还在排队的提交记成快照（{@link JudgeQueueStatus}，排队状态接口用它算人数），
 *   领取成功时告诉提交人开始判了。</li>
 * </ul>
 * 多实例部署时依靠领取的原子条件更新防重复判题。
 */
@Component
@Slf4j
@ConditionalOnProperty(prefix = "judge.queue", name = "enabled", havingValue = "true", matchIfMissing = true)
public class JudgeTaskDispatcher {

    static final long MIN_PAUSE_MILLIS = 2_000L;

    static final long MAX_PAUSE_MILLIS = 60_000L;

    /**
     * 探活不通时隔多久再探：探活不占提交的派发机会，可以探得勤一些，沙箱一回来就接着判
     */
    static final long HEALTH_RETRY_MILLIS = 2_000L;

    /**
     * 一次领取时最多看几条：最老的那条被别的实例抢走了就看下一条
     */
    private static final int CLAIM_TRIES = 5;

    /**
     * 排队快照最多记多少条：再多的只算总数，位置由页面轮询兜底
     */
    static final int QUEUE_SNAPSHOT_LIMIT = 2000;

    @Resource
    private QuestionSubmitService questionSubmitService;

    @Resource
    private JudgeService judgeService;

    @Resource(name = "judgeExecutor")
    private ExecutorService judgeExecutor;

    @Resource
    private SandboxSlots slots;

    @Resource
    private JudgeQueueStatus queueStatus;

    /**
     * 兜底轮询的间隔
     */
    @Value("${judge.queue.poll-interval-ms:1000}")
    private long pollIntervalMillis;

    /**
     * 卡死 RUNNING 的判定分钟数：沙箱的读取超时不超过它减 1 分钟，
     * 超过这么久仍是 RUNNING 的记录只可能是进程中断遗留。0 表示关闭卡死恢复。
     */
    @Value("${judge.queue.stale-running-minutes:10}")
    private int staleRunningMinutes;

    /**
     * 一个提交最多派几次
     */
    @Value("${judge.queue.max-attempts:3}")
    private int maxAttempts;

    private final Object wakeLock = new Object();

    private boolean wakeRequested;

    private volatile boolean running;

    private Thread loopThread;

    /**
     * 已经派出去、还没判完的
     */
    private final AtomicInteger inFlight = new AtomicInteger();

    /**
     * 沙箱出错后的暂停：pauseMillis 是这一轮暂停多久（每次翻倍），pausedUntil 之前不派；
     * 暂停结束后 probing 为 true，只派一个试试，判完了才恢复正常
     */
    private long pauseMillis;

    private volatile long pausedUntil;

    private volatile boolean probing;

    /**
     * 第几阵沙箱故障（每次开始暂停加一，读写都在 this 上同步）。派发时记下当时的值，判成了以后值没变，
     * 说明它是在最近一次故障之后才派出去的，沙箱确实好了；值变了的是故障之前就派出去的，
     * 它判成了说明不了什么（例如沙箱只拒新请求，已经在跑的照样跑完）
     */
    private long failureCount;

    /**
     * 上一次探活没通过（只在调度线程里读写，用来只在变化时记日志）
     */
    private boolean sandboxDown;

    @PostConstruct
    public void init() {
        ThrowUtils.throwIf(maxAttempts <= 0, ErrorCode.SYSTEM_ERROR, "judge.queue.max-attempts 必须 > 0");
        ThrowUtils.throwIf(pollIntervalMillis <= 0, ErrorCode.SYSTEM_ERROR, "judge.queue.poll-interval-ms 必须 > 0");
        slots.onRelease(this::wake);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        running = true;
        loopThread = Thread.ofPlatform().name("judge-dispatcher").daemon(true).start(this::loop);
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (loopThread != null) {
            loopThread.interrupt();
        }
    }

    /**
     * 有新提交：事务提交后立刻派发（事务回滚了就不会收到）
     */
    @TransactionalEventListener(fallbackExecution = true)
    public void onSubmissionQueued(SubmissionQueuedEvent event) {
        wake();
    }

    /**
     * 判题线程遇到沙箱没给出结果，在把提交退回排队之前通知这里：马上暂停，免得刚退回的提交又被领走
     */
    @EventListener
    public void onSandboxFailed(SandboxFailedEvent event) {
        sandboxFailed();
    }

    public void wake() {
        synchronized (wakeLock) {
            wakeRequested = true;
            wakeLock.notifyAll();
        }
    }

    private void loop() {
        while (running) {
            try {
                dispatchWaitingTasks();
                refreshQueueStatus();
                long untilResume = pausedUntil - System.currentTimeMillis();
                awaitWake(untilResume > 0 ? untilResume : pollIntervalMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Throwable e) {
                log.error("判题调度出错", e);
                try {
                    awaitWake(pollIntervalMillis);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void awaitWake(long millis) throws InterruptedException {
        synchronized (wakeLock) {
            long deadline = System.currentTimeMillis() + millis;
            while (!wakeRequested) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) {
                    break;
                }
                wakeLock.wait(left);
            }
            wakeRequested = false;
        }
    }

    /**
     * 派发：有空名额就领取最老的待判题提交，交给判题线程。
     * 单一的派发入口保证排队公平：排队状态接口展示的位数与实际派发顺序一致。
     */
    public void dispatchWaitingTasks() {
        if (probing && canDispatch() && !sandboxBack()) {
            return;
        }
        while (canDispatch() && slots.tryAcquire()) {
            QuestionSubmit claimed;
            try {
                claimed = claimNext();
            } catch (RuntimeException e) {
                slots.releaseUnused();
                log.error("领取待判题提交失败", e);
                return;
            }
            if (claimed == null) {
                slots.releaseUnused();
                return;
            }
            long questionSubmitId = claimed.getId();
            queueStatus.started(claimed);
            inFlight.incrementAndGet();
            long failuresAtDispatch = failureCount();
            try {
                judgeExecutor.execute(() -> runJudge(questionSubmitId, failuresAtDispatch));
            } catch (RejectedExecutionException e) {
                inFlight.decrementAndGet();
                slots.releaseUnused();
                log.error("判题任务派发失败，提交退回排队，questionSubmitId={}", questionSubmitId, e);
                requeueQuietly(questionSubmitId);
                return;
            }
        }
    }

    private boolean canDispatch() {
        if (System.currentTimeMillis() < pausedUntil) {
            return false;
        }
        return !probing || inFlight.get() == 0;
    }

    /**
     * 暂停过后、派一个试试之前先探活：沙箱还连不上（重启中、进程没了）就再等一会儿，不领取提交。
     * 没有排队的提交时不探。
     */
    private boolean sandboxBack() {
        if (questionSubmitService.getNextWaitingSubmission() == null) {
            return false;
        }
        if (judgeService.sandboxAvailable()) {
            if (sandboxDown) {
                sandboxDown = false;
                log.info("沙箱能连上了，先派一个试试");
            }
            return true;
        }
        if (!sandboxDown) {
            sandboxDown = true;
            log.warn("沙箱连不上，每 {} 秒探一次，排队的提交先等着", HEALTH_RETRY_MILLIS / 1000);
        }
        pauseUntil(System.currentTimeMillis() + HEALTH_RETRY_MILLIS);
        return false;
    }

    private synchronized void pauseUntil(long until) {
        pausedUntil = Math.max(pausedUntil, until);
    }

    private QuestionSubmit claimNext() {
        for (int i = 0; i < CLAIM_TRIES; i++) {
            QuestionSubmit next = questionSubmitService.getNextWaitingSubmission();
            if (next == null) {
                return null;
            }
            if (questionSubmitService.claimWaitingSubmission(next.getId())) {
                return next;
            }
        }
        return null;
    }

    /**
     * 把还在排队的提交记成快照（排队状态接口用），位置变了的推给提交人。出错只记日志，下一轮再来
     */
    void refreshQueueStatus() {
        try {
            List<QuestionSubmit> waiting = questionSubmitService.listWaiting(QUEUE_SNAPSHOT_LIMIT);
            long total = waiting.size() < QUEUE_SNAPSHOT_LIMIT ? waiting.size() : questionSubmitService.countWaiting();
            queueStatus.refresh(waiting, total);
        } catch (RuntimeException e) {
            log.warn("记排队快照失败：{}", e.getMessage());
        }
    }

    private void runJudge(long questionSubmitId, long failuresAtDispatch) {
        JudgeOutcome outcome = JudgeOutcome.FAILED;
        try {
            outcome = judgeService.judgeClaimed(questionSubmitId);
        } catch (Throwable e) {
            log.error("判题任务执行失败，questionSubmitId={}", questionSubmitId, e);
        } finally {
            onOutcome(outcome, failuresAtDispatch);
            inFlight.decrementAndGet();
            slots.release();
        }
    }

    /**
     * @param failuresAtDispatch 派发时的 failureCount
     */
    synchronized void onOutcome(JudgeOutcome outcome, long failuresAtDispatch) {
        switch (outcome) {
            // 一般已经在 onSandboxFailed 暂停过了，这里不会再翻倍
            case REQUEUED, GAVE_UP -> sandboxFailed();
            case COMPLETED -> {
                if (failuresAtDispatch != failureCount) {
                    // 故障之前就派出去的，判成了也不能说明沙箱好了，接着暂停、试探
                    return;
                }
                if (probing || pauseMillis > 0) {
                    log.info("沙箱恢复，继续派发");
                }
                pauseMillis = 0;
                probing = false;
            }
            default -> {
                // FAILED（后端自己出错）、SKIPPED 和沙箱好坏无关
            }
        }
    }

    private synchronized void sandboxFailed() {
        long now = System.currentTimeMillis();
        if (now < pausedUntil) {
            // 同一阵故障里别的判题也失败了（或者同一次失败先收到了通知），已经在暂停，不再翻倍
            return;
        }
        pauseMillis = pauseMillis == 0 ? MIN_PAUSE_MILLIS : Math.min(pauseMillis * 2, MAX_PAUSE_MILLIS);
        pausedUntil = now + pauseMillis;
        probing = true;
        failureCount++;
        log.warn("沙箱没给出结果，暂停派发 {} 秒，之后先探活、再派一个试试", pauseMillis / 1000);
    }

    synchronized long failureCount() {
        return failureCount;
    }

    private void requeueQuietly(long questionSubmitId) {
        try {
            questionSubmitService.requeueRunningSubmission(questionSubmitId);
        } catch (RuntimeException e) {
            log.error("提交退回排队失败，等卡死回收，questionSubmitId={}", questionSubmitId, e);
        }
    }

    /**
     * 卡死恢复：RUNNING 且 updateTime 早于阈值的记录说明判题进程中断、结果已丢失，
     * 重置回 WAITING 由后续派发重判；已经派满次数的判系统错误。
     */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void recoverStaleRunningSubmissions() {
        if (staleRunningMinutes <= 0) {
            return;
        }
        Date staleThreshold = new Date(System.currentTimeMillis() - staleRunningMinutes * 60_000L);
        JudgeInfo judgeInfo = new JudgeInfo();
        judgeInfo.setMessage(JudgeInfoMessageEnum.SYSTEM_ERROR.getValue()
                + "\n判题一直没有完成，试了 " + maxAttempts + " 次，请稍后重新提交");
        try {
            int[] recovered = questionSubmitService.recoverStaleRunningSubmissions(
                    staleThreshold, maxAttempts, JSONUtil.toJsonStr(judgeInfo));
            if (recovered[0] > 0 || recovered[1] > 0) {
                log.warn("回收卡死的判题中记录：重新排队 {} 条，派满次数判失败 {} 条，threshold={}",
                        recovered[0], recovered[1], staleThreshold);
            }
            if (recovered[0] > 0) {
                wake();
            }
        } catch (Exception e) {
            log.error("回收卡死判题记录失败，threshold={}", staleThreshold, e);
        }
    }

    // region 测试用

    boolean isPaused() {
        return System.currentTimeMillis() < pausedUntil;
    }

    boolean isProbing() {
        return probing;
    }

    int inFlight() {
        return inFlight.get();
    }

    // endregion
}
