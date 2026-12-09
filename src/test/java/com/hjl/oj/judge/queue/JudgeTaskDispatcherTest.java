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
import java.util.List;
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
        Deque<QuestionSubmit> waiting = queueOf(1L, 2L, 3L, 4L);
        when(questionSubmitService.getNextWaitingSubmission()).thenAnswer(invocation -> waiting.poll());
        when(questionSubmitService.claimWaitingSubmission(anyLong())).thenReturn(true);
        when(judgeService.judgeClaimed(1L)).thenReturn(JudgeOutcome.REQUEUED);
        when(judgeService.judgeClaimed(2L)).thenReturn(JudgeOutcome.COMPLETED);
        ManualExecutor executor = new ManualExecutor();
        SandboxSlots slots = new SandboxSlots(2);
        JudgeTaskDispatcher dispatcher = dispatcher(executor, slots);

        dispatcher.dispatchWaitingTasks();
        assertEquals(2, executor.pending());
        executor.runNext();

        // 沙箱没给结果：暂停派发，名额空着也不派
        assertTrue(dispatcher.isPaused());
        assertTrue(dispatcher.isProbing());
        dispatcher.dispatchWaitingTasks();
        verify(questionSubmitService, never()).claimWaitingSubmission(3L);

        // 暂停结束后先只派一个试试：还有一个在判（2 号）时不派
        endPause(dispatcher);
        dispatcher.dispatchWaitingTasks();
        verify(questionSubmitService, never()).claimWaitingSubmission(3L);

        // 2 号判完、沙箱是好的：恢复正常，两个名额都用上
        executor.runNext();
        assertFalse(dispatcher.isProbing());
        dispatcher.dispatchWaitingTasks();
        verify(questionSubmitService).claimWaitingSubmission(3L);
        verify(questionSubmitService).claimWaitingSubmission(4L);
    }

    @Test
    void pauseDoublesWhileSandboxKeepsFailingAndIsCapped() {
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, new SandboxSlots(2));
        List<Long> pauses = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            endPause(dispatcher);
            dispatcher.onOutcome(JudgeOutcome.REQUEUED);
            pauses.add((Long) ReflectionTestUtils.getField(dispatcher, "pauseMillis"));
        }
        assertEquals(List.of(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L, 60_000L), pauses);

        // 同一阵故障里另一个判题也失败：已经在暂停，不再翻倍
        dispatcher.onOutcome(JudgeOutcome.GAVE_UP);
        assertEquals(60_000L, ReflectionTestUtils.getField(dispatcher, "pauseMillis"));

        dispatcher.onOutcome(JudgeOutcome.COMPLETED);
        assertEquals(0L, ReflectionTestUtils.getField(dispatcher, "pauseMillis"));
        assertFalse(dispatcher.isProbing());
    }

    @Test
    void backendFailuresDoNotPauseDispatch() {
        JudgeTaskDispatcher dispatcher = dispatcher(Runnable::run, new SandboxSlots(2));

        dispatcher.onOutcome(JudgeOutcome.FAILED);
        dispatcher.onOutcome(JudgeOutcome.SKIPPED);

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
