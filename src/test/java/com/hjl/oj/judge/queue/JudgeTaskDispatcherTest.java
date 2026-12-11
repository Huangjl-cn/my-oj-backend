package com.hjl.oj.judge.queue;

import cn.hutool.json.JSONUtil;
import com.hjl.oj.judge.JudgeOutcome;
import com.hjl.oj.judge.JudgeService;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.enums.JudgeInfoMessageEnum;
import com.hjl.oj.service.QuestionSubmitService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JudgeTaskDispatcherTest {

    @Mock
    private QuestionSubmitService questionSubmitService;

    @Mock
    private JudgeService judgeService;

    @Mock
    private JudgeQueueStatus queueStatus;

    @Test
    void dispatchRespectsSlotsAndClaimsInTheDispatcherThread() {
        Deque<QuestionSubmit> waiting = queueOf(1L, 2L, 3L, 4L, 5L);
        when(questionSubmitService.getNextWaitingSubmission()).thenAnswer(invocation -> waiting.poll());
        when(questionSubmitService.claimWaitingSubmission(anyLong())).thenReturn(true);
        when(judgeService.judgeClaimed(anyLong())).thenReturn(JudgeOutcome.COMPLETED);
        ManualExecutor executor = new ManualExecutor();
        SandboxSlots slots = new SandboxSlots(2);
        JudgeTaskDispatcher dispatcher = dispatcher(executor, slots);

        dispatcher.dispatchWaitingTasks();

        // 两个名额：领取了两条、交出去两条，还没开始判
        assertEquals(2, executor.pending());
        verify(questionSubmitService).claimWaitingSubmission(1L);
        verify(questionSubmitService).claimWaitingSubmission(2L);
        verify(questionSubmitService, never()).claimWaitingSubmission(3L);
        assertEquals(0, slots.available());

        // 判完一个，名额回来，下一轮派第三条
        executor.runNext();
        assertEquals(1, slots.available());
        dispatcher.dispatchWaitingTasks();
        verify(questionSubmitService).claimWaitingSubmission(3L);
        assertEquals(2, executor.pending());
    }

    @Test
    void dispatchJudgesWaitingSubmissionsInSubmissionOrder() {
        Deque<QuestionSubmit> waiting = queueOf(1L, 2L, 3L);
        when(questionSubmitService.getNextWaitingSubmission()).thenAnswer(invocation -> waiting.poll());
        when(questionSubmitService.claimWaitingSubmission(anyLong())).thenReturn(true);
        List<Long> judged = new ArrayList<>();
        when(judgeService.judgeClaimed(anyLong())).thenAnswer(invocation -> {
            judged.add(invocation.getArgument(0));
            return JudgeOutcome.COMPLETED;
        });
        SandboxSlots slots = new SandboxSlots(1);
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, slots);

        dispatcher.dispatchWaitingTasks();

        assertEquals(List.of(1L, 2L, 3L), judged);
        assertEquals(1, slots.available());
    }

    @Test
    void theSubmitterHearsWhenJudgingStarts() {
        QuestionSubmit head = submit(1L);
        head.setUserId(1000L);
        when(questionSubmitService.getNextWaitingSubmission()).thenReturn(head, (QuestionSubmit) null);
        when(questionSubmitService.claimWaitingSubmission(1L)).thenReturn(true);
        when(judgeService.judgeClaimed(1L)).thenReturn(JudgeOutcome.COMPLETED);
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, new SandboxSlots(1));

        dispatcher.dispatchWaitingTasks();

        verify(queueStatus).started(head);
    }

    @Test
    void theQueueSnapshotCountsOnlyWhenItIsCapped() {
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, new SandboxSlots(1));
        List<QuestionSubmit> few = List.of(submit(1L), submit(2L));
        when(questionSubmitService.listWaiting(JudgeTaskDispatcher.QUEUE_SNAPSHOT_LIMIT)).thenReturn(few);

        dispatcher.refreshQueueStatus();

        verify(queueStatus).refresh(few, 2);
        verify(questionSubmitService, never()).countWaiting();

        List<QuestionSubmit> full = new ArrayList<>();
        for (long id = 1; id <= JudgeTaskDispatcher.QUEUE_SNAPSHOT_LIMIT; id++) {
            full.add(submit(id));
        }
        when(questionSubmitService.listWaiting(JudgeTaskDispatcher.QUEUE_SNAPSHOT_LIMIT)).thenReturn(full);
        when(questionSubmitService.countWaiting()).thenReturn(5000L);

        dispatcher.refreshQueueStatus();

        verify(queueStatus).refresh(full, 5000L);
    }

    @Test
    void aFailedSnapshotIsJustSkipped() {
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, new SandboxSlots(1));
        when(questionSubmitService.listWaiting(anyInt())).thenThrow(new IllegalStateException("db down"));

        dispatcher.refreshQueueStatus();

        verify(queueStatus, never()).refresh(any(), anyLong());
    }

    @Test
    void dispatchMovesOnWhenTheOldestWasClaimedElsewhere() {
        Deque<QuestionSubmit> waiting = queueOf(1L, 2L);
        when(questionSubmitService.getNextWaitingSubmission()).thenAnswer(invocation -> waiting.poll());
        when(questionSubmitService.claimWaitingSubmission(1L)).thenReturn(false);
        when(questionSubmitService.claimWaitingSubmission(2L)).thenReturn(true);
        when(judgeService.judgeClaimed(2L)).thenReturn(JudgeOutcome.COMPLETED);
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, new SandboxSlots(1));

        dispatcher.dispatchWaitingTasks();

        verify(judgeService).judgeClaimed(2L);
        verify(judgeService, never()).judgeClaimed(1L);
    }

    @Test
    void dispatchGivesBackTheSlotWithoutWakingWhenQueueEmpty() {
        when(questionSubmitService.getNextWaitingSubmission()).thenReturn(null);
        SandboxSlots slots = new SandboxSlots(2);
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, slots);
        List<String> wakes = new ArrayList<>();
        slots.onRelease(() -> wakes.add("wake"));

        dispatcher.dispatchWaitingTasks();

        assertEquals(2, slots.available());
        // 空队列归还名额不叫醒调度器，否则会空转
        assertTrue(wakes.isEmpty());
        verify(questionSubmitService, times(1)).getNextWaitingSubmission();
        verify(judgeService, never()).judgeClaimed(anyLong());
    }

    @Test
    void dispatchRecoversWhenPollingFails() {
        when(questionSubmitService.getNextWaitingSubmission())
                .thenThrow(new IllegalStateException("db down"))
                .thenReturn(submit(7L))
                .thenReturn(null);
        when(questionSubmitService.claimWaitingSubmission(7L)).thenReturn(true);
        when(judgeService.judgeClaimed(7L)).thenReturn(JudgeOutcome.COMPLETED);
        SandboxSlots slots = new SandboxSlots(1);
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, slots);

        dispatcher.dispatchWaitingTasks();
        assertEquals(1, slots.available());

        dispatcher.dispatchWaitingTasks();
        verify(judgeService).judgeClaimed(7L);
        assertEquals(1, slots.available());
    }

    @Test
    void sandboxFailurePausesDispatchThenProbesWithOneSubmission() {
        FakeQueue queue = new FakeQueue(1L, 2L, 3L, 4L);
        queue.stub(questionSubmitService);
        when(judgeService.judgeClaimed(anyLong())).thenAnswer(invocation -> {
            long id = invocation.getArgument(0);
            if (id == 1L && queue.attempts(1L) == 1) {
                queue.requeue(1L);
                return JudgeOutcome.REQUEUED;
            }
            return JudgeOutcome.COMPLETED;
        });
        when(judgeService.sandboxAvailable()).thenReturn(true);
        ManualExecutor executor = new ManualExecutor();
        JudgeTaskDispatcher dispatcher = dispatcher(executor, new SandboxSlots(2));

        dispatcher.dispatchWaitingTasks();
        assertEquals(2, executor.pending());
        executor.runNext();

        // 沙箱没给结果：暂停派发，名额空着也不派
        assertTrue(dispatcher.isPaused());
        assertTrue(dispatcher.isProbing());
        dispatcher.dispatchWaitingTasks();
        assertEquals(1, queue.attempts(1L));
        assertEquals(0, queue.attempts(3L));

        // 暂停结束后先只派一个试试：还有一个在判（2 号）时不派
        endPause(dispatcher);
        dispatcher.dispatchWaitingTasks();
        assertEquals(0, queue.attempts(3L));

        // 2 号是出事之前派出去的，它判成了不算沙箱好了（例如沙箱只拒新请求）：接着试探，只派排在最前面的 1 号
        executor.runNext();
        assertTrue(dispatcher.isProbing());
        dispatcher.dispatchWaitingTasks();
        assertEquals(2, queue.attempts(1L));
        assertEquals(1, executor.pending());
        assertEquals(0, queue.attempts(3L));

        // 1 号这次判成了：沙箱好了，恢复正常，两个名额都用上
        executor.runNext();
        assertFalse(dispatcher.isProbing());
        dispatcher.dispatchWaitingTasks();
        assertEquals(1, queue.attempts(3L));
        assertEquals(1, queue.attempts(4L));
    }

    @Test
    void requeuedSubmissionIsNotClaimedAgainBeforeTheJudgeThreadReturns() {
        // 判题线程先通知暂停、再退回排队；以前反过来，这中间别的判题判完空出名额，刚退回的提交马上又被领走、再失败一次
        FakeQueue queue = new FakeQueue(1L, 2L, 3L);
        queue.stub(questionSubmitService);
        ManualExecutor executor = new ManualExecutor();
        JudgeTaskDispatcher dispatcher = dispatcher(executor, new SandboxSlots(2));
        when(judgeService.judgeClaimed(anyLong())).thenAnswer(invocation -> {
            long id = invocation.getArgument(0);
            if (id != 1L) {
                return JudgeOutcome.COMPLETED;
            }
            dispatcher.onSandboxFailed(new SandboxFailedEvent(1L));
            queue.requeue(1L);
            // 退回以后、返回之前：2 号判完空出名额，调度线程又跑了一轮
            executor.runNext();
            dispatcher.dispatchWaitingTasks();
            return JudgeOutcome.REQUEUED;
        });

        dispatcher.dispatchWaitingTasks();
        executor.runNext();

        assertEquals(1, queue.attempts(1L));
        assertEquals(0, queue.attempts(3L));
        assertTrue(dispatcher.isPaused());
        assertTrue(dispatcher.isProbing());
        assertEquals(JudgeTaskDispatcher.MIN_PAUSE_MILLIS, ReflectionTestUtils.getField(dispatcher, "pauseMillis"));
    }

    @Test
    void afterAFailureWaitsForHealthBeforeSpendingAnySubmissionsAttempt() {
        // 以前暂停过后直接拿排在最前面的提交去试：沙箱重启的那几秒里，同一个提交被试三次就判了系统错误
        FakeQueue queue = new FakeQueue(1L, 2L);
        queue.stub(questionSubmitService);
        when(judgeService.judgeClaimed(anyLong())).thenAnswer(invocation -> {
            long id = invocation.getArgument(0);
            if (id == 1L && queue.attempts(1L) == 1) {
                queue.requeue(1L);
                return JudgeOutcome.REQUEUED;
            }
            return JudgeOutcome.COMPLETED;
        });
        when(judgeService.sandboxAvailable()).thenReturn(false, false, true);
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, new SandboxSlots(1));

        // 1 号判的时候沙箱出事：退回排队，暂停
        dispatcher.dispatchWaitingTasks();
        assertTrue(dispatcher.isPaused());
        assertEquals(1, queue.attempts(1L));

        // 沙箱还连不上：不领取，过 2 秒再探，暂停时长不翻倍
        for (int i = 0; i < 2; i++) {
            endPause(dispatcher);
            long before = System.currentTimeMillis();
            dispatcher.dispatchWaitingTasks();
            long pausedUntil = (Long) ReflectionTestUtils.getField(dispatcher, "pausedUntil");
            assertTrue(pausedUntil >= before + JudgeTaskDispatcher.HEALTH_RETRY_MILLIS
                    && pausedUntil <= System.currentTimeMillis() + JudgeTaskDispatcher.HEALTH_RETRY_MILLIS);
            assertEquals(JudgeTaskDispatcher.MIN_PAUSE_MILLIS, ReflectionTestUtils.getField(dispatcher, "pauseMillis"));
        }
        assertEquals(1, queue.attempts(1L));
        assertEquals(0, queue.attempts(2L));

        // 连上了：先派 1 号试试，判完恢复正常，接着派 2 号
        endPause(dispatcher);
        dispatcher.dispatchWaitingTasks();
        assertEquals(2, queue.attempts(1L));
        assertEquals(1, queue.attempts(2L));
        assertFalse(dispatcher.isProbing());
        verify(judgeService, times(3)).sandboxAvailable();
    }

    @Test
    void probeThatFailsAfterHealthPassesStillBacksOff() {
        // 沙箱活着、但判一个错一个（例如 Docker 出了问题）：照样一次只派一个、暂停翻倍，用掉提交的机会
        FakeQueue queue = new FakeQueue(1L);
        queue.stub(questionSubmitService);
        when(judgeService.judgeClaimed(anyLong())).thenAnswer(invocation -> {
            queue.requeue(invocation.getArgument(0));
            return JudgeOutcome.REQUEUED;
        });
        when(judgeService.sandboxAvailable()).thenReturn(true);
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, new SandboxSlots(2));

        dispatcher.dispatchWaitingTasks();
        endPause(dispatcher);
        dispatcher.dispatchWaitingTasks();

        assertEquals(2, queue.attempts(1L));
        assertEquals(4_000L, ReflectionTestUtils.getField(dispatcher, "pauseMillis"));
        assertTrue(dispatcher.isProbing());
    }

    @Test
    void doesNotProbeHealthWhenNothingIsWaiting() {
        when(questionSubmitService.getNextWaitingSubmission()).thenReturn(null);
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, new SandboxSlots(1));
        dispatcher.onOutcome(JudgeOutcome.REQUEUED, dispatcher.failureCount());
        endPause(dispatcher);

        dispatcher.dispatchWaitingTasks();

        verify(judgeService, never()).sandboxAvailable();
        verify(questionSubmitService, never()).claimWaitingSubmission(anyLong());
        assertTrue(dispatcher.isProbing());
    }

    @Test
    void pauseDoublesWhileSandboxKeepsFailingAndIsCapped() {
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, new SandboxSlots(2));
        List<Long> pauses = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            endPause(dispatcher);
            dispatcher.onOutcome(JudgeOutcome.REQUEUED, dispatcher.failureCount());
            pauses.add((Long) ReflectionTestUtils.getField(dispatcher, "pauseMillis"));
        }
        assertEquals(List.of(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L, 60_000L), pauses);

        // 同一阵故障里另一个判题也失败：已经在暂停，不再翻倍
        dispatcher.onOutcome(JudgeOutcome.GAVE_UP, dispatcher.failureCount());
        assertEquals(60_000L, ReflectionTestUtils.getField(dispatcher, "pauseMillis"));

        dispatcher.onOutcome(JudgeOutcome.COMPLETED, dispatcher.failureCount());
        assertEquals(0L, ReflectionTestUtils.getField(dispatcher, "pauseMillis"));
        assertFalse(dispatcher.isProbing());
    }

    @Test
    void backendFailuresDoNotPauseDispatch() {
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, new SandboxSlots(2));

        dispatcher.onOutcome(JudgeOutcome.FAILED, dispatcher.failureCount());
        dispatcher.onOutcome(JudgeOutcome.SKIPPED, dispatcher.failureCount());

        assertFalse(dispatcher.isPaused());
        assertFalse(dispatcher.isProbing());
    }

    @Test
    void judgeThatThrowsStillGivesBackItsSlot() {
        Deque<QuestionSubmit> waiting = queueOf(1L);
        when(questionSubmitService.getNextWaitingSubmission()).thenAnswer(invocation -> waiting.poll());
        when(questionSubmitService.claimWaitingSubmission(1L)).thenReturn(true);
        when(judgeService.judgeClaimed(1L)).thenThrow(new StackOverflowError());
        SandboxSlots slots = new SandboxSlots(1);
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, slots);

        dispatcher.dispatchWaitingTasks();

        assertEquals(1, slots.available());
        assertEquals(0, dispatcher.inFlight());
    }

    @Test
    void recoverStaleRunningSubmissionsRequeuesOrFailsWithConfiguredLimits() {
        when(questionSubmitService.recoverStaleRunningSubmissions(any(), anyInt(), any())).thenReturn(new int[]{1, 1});
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, new SandboxSlots(2));
        ReflectionTestUtils.setField(dispatcher, "staleRunningMinutes", 7);
        long before = System.currentTimeMillis();

        dispatcher.recoverStaleRunningSubmissions();

        long after = System.currentTimeMillis();
        ArgumentCaptor<Date> threshold = ArgumentCaptor.forClass(Date.class);
        ArgumentCaptor<String> judgeInfo = ArgumentCaptor.forClass(String.class);
        verify(questionSubmitService).recoverStaleRunningSubmissions(threshold.capture(), eq(3), judgeInfo.capture());
        long thresholdMillis = threshold.getValue().getTime();
        assertTrue(thresholdMillis >= before - 7 * 60_000L && thresholdMillis <= after - 7 * 60_000L);
        String message = JSONUtil.toBean(judgeInfo.getValue(), JudgeInfo.class).getMessage();
        assertTrue(message.startsWith(JudgeInfoMessageEnum.SYSTEM_ERROR.getValue() + "\n"), message);
    }

    @Test
    void recoverStaleRunningSubmissionsSkipsWhenDisabled() {
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, new SandboxSlots(2));
        ReflectionTestUtils.setField(dispatcher, "staleRunningMinutes", 0);

        dispatcher.recoverStaleRunningSubmissions();

        verify(questionSubmitService, never()).recoverStaleRunningSubmissions(any(), anyInt(), any());
    }

    private JudgeTaskDispatcher dispatcher(java.util.concurrent.Executor executor, SandboxSlots slots) {
        JudgeTaskDispatcher dispatcher = new JudgeTaskDispatcher();
        ReflectionTestUtils.setField(dispatcher, "questionSubmitService", questionSubmitService);
        ReflectionTestUtils.setField(dispatcher, "judgeService", judgeService);
        ReflectionTestUtils.setField(dispatcher, "judgeExecutor",
                executor instanceof ManualExecutor manual ? manual : new DirectExecutor(executor));
        ReflectionTestUtils.setField(dispatcher, "slots", slots);
        ReflectionTestUtils.setField(dispatcher, "queueStatus", queueStatus);
        ReflectionTestUtils.setField(dispatcher, "pollIntervalMillis", 1000L);
        ReflectionTestUtils.setField(dispatcher, "staleRunningMinutes", 10);
        ReflectionTestUtils.setField(dispatcher, "maxAttempts", 3);
        dispatcher.init();
        return dispatcher;
    }

    private static void endPause(JudgeTaskDispatcher dispatcher) {
        ReflectionTestUtils.setField(dispatcher, "pausedUntil", 0L);
    }

    private static Deque<QuestionSubmit> queueOf(Long... ids) {
        Deque<QuestionSubmit> queue = new ArrayDeque<>();
        for (Long id : ids) {
            queue.add(submit(id));
        }
        return queue;
    }

    private static QuestionSubmit submit(long id) {
        QuestionSubmit submit = new QuestionSubmit();
        submit.setId(id);
        return submit;
    }

    /**
     * 假的提交表：WAITING 的按 id 排，领取时拿走（派发次数加一），退回排队时放回去
     */
    private static final class FakeQueue {

        private final TreeSet<Long> waiting = new TreeSet<>();

        private final Map<Long, Integer> attempts = new HashMap<>();

        FakeQueue(Long... ids) {
            waiting.addAll(List.of(ids));
        }

        void stub(QuestionSubmitService service) {
            when(service.getNextWaitingSubmission())
                    .thenAnswer(invocation -> waiting.isEmpty() ? null : submit(waiting.first()));
            when(service.claimWaitingSubmission(anyLong())).thenAnswer(invocation -> {
                long id = invocation.getArgument(0);
                if (!waiting.remove(id)) {
                    return false;
                }
                attempts.merge(id, 1, Integer::sum);
                return true;
            });
        }

        void requeue(long id) {
            waiting.add(id);
        }

        int attempts(long id) {
            return attempts.getOrDefault(id, 0);
        }
    }

    /**
     * 交出去的任务先攒着，测试里一个个手动跑
     */
    private static final class ManualExecutor extends AbstractExecutorService {

        private final Deque<Runnable> tasks = new ArrayDeque<>();

        @Override
        public void execute(Runnable command) {
            tasks.add(command);
        }

        int pending() {
            return tasks.size();
        }

        void runNext() {
            tasks.poll().run();
        }

        @Override
        public void shutdown() {
        }

        @Override
        public List<Runnable> shutdownNow() {
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return false;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return true;
        }
    }

    /**
     * 在当前线程里直接跑
     */
    private static final class DirectExecutor extends AbstractExecutorService {

        private final java.util.concurrent.Executor delegate;

        DirectExecutor(java.util.concurrent.Executor delegate) {
            this.delegate = delegate;
        }

        @Override
        public void execute(Runnable command) {
            delegate.execute(command);
        }

        @Override
        public void shutdown() {
        }

        @Override
        public List<Runnable> shutdownNow() {
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return false;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return true;
        }
    }
}
