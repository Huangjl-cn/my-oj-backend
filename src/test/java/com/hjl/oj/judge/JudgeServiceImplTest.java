package com.hjl.oj.judge;

import cn.hutool.json.JSONUtil;
import com.fasterxml.jackson.databind.node.IntNode;
import com.hjl.oj.judge.codesandbox.CodeSandbox;
import com.hjl.oj.judge.codesandbox.SandboxUnavailableException;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeRequest;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeResponse;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.judge.queue.SandboxFailedEvent;
import com.hjl.oj.judge.strategy.model.JudgeContext;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionJudgeCase;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.enums.JudgeInfoMessageEnum;
import com.hjl.oj.model.enums.QuestionSubmitStatusEnum;
import com.hjl.oj.service.JudgeCaseDataService;
import com.hjl.oj.service.QuestionJudgeCaseService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.QuestionSubmitService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JudgeServiceImplTest {

    private static final long SUBMIT_ID = 1L;
    /**
     * 题目参数定义的原始 JSON。内容无关紧要：反序列化由 mock 的 judgeCaseDataService 接管（见 prepareJudgeCases）。
     */
    private static final String MOCKED_JUDGE_CASE_JSON = "mocked-judge-case";

    @Mock
    private QuestionService questionService;

    @Mock
    private QuestionSubmitService questionSubmitService;

    @Mock
    private JudgeManager judgeManager;

    @Mock
    private JudgeCaseDataService judgeCaseDataService;

    @Mock
    private QuestionJudgeCaseService questionJudgeCaseService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private JudgeServiceImpl judgeService;

    private QuestionSubmit questionSubmit;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(judgeService, "type", "example");
        ReflectionTestUtils.setField(judgeService, "maxAttempts", 3);
        questionSubmit = new QuestionSubmit();
        questionSubmit.setId(SUBMIT_ID);
        questionSubmit.setQuestionId(2L);
        questionSubmit.setLanguage("java");
        questionSubmit.setCode("class Main {} ");
        // 已经领取：判题中、派了 1 次
        questionSubmit.setStatus(QuestionSubmitStatusEnum.RUNNING.getValue());
        questionSubmit.setJudgeAttempts(1);
        lenient().when(questionSubmitService.getById(SUBMIT_ID)).thenReturn(questionSubmit);
        lenient().when(questionSubmitService.updateStatusIfCurrent(eq(SUBMIT_ID), eq(QuestionSubmitStatusEnum.RUNNING),
                eq(QuestionSubmitStatusEnum.FAILED), any())).thenReturn(true);
    }

    @Test
    void processSubmissionSkipsWhenSubmissionWasAlreadyClaimed() {
        when(questionSubmitService.claimWaitingSubmission(SUBMIT_ID)).thenReturn(false);

        // 抢占失败是重复派发时的正常竞争，静默跳过而不是抛异常
        assertEquals(JudgeOutcome.SKIPPED, judgeService.processSubmission(SUBMIT_ID));

        verify(questionSubmitService, never()).getById(anyLong());
        verify(judgeManager, never()).applyStrategy(any());
    }

    @Test
    void processSubmissionClaimsThenJudges() {
        when(questionSubmitService.claimWaitingSubmission(SUBMIT_ID)).thenReturn(true);
        Question question = question();
        prepareJudgeCases(question);
        when(judgeManager.applyStrategy(any())).thenReturn(accepted());

        assertEquals(JudgeOutcome.COMPLETED, judgeService.processSubmission(SUBMIT_ID));
    }

    @Test
    void judgeClaimedSkipsSubmissionThatIsNotRunning() {
        questionSubmit.setStatus(QuestionSubmitStatusEnum.SUCCEED.getValue());

        assertEquals(JudgeOutcome.SKIPPED, judgeService.judgeClaimed(SUBMIT_ID));

        verify(judgeManager, never()).applyStrategy(any());
        verify(questionSubmitService, never()).updateStatusIfCurrent(anyLong(), any(), any(), any());
    }

    @Test
    void judgeClaimedMarksSubmissionSucceedAfterJudgingCompletes() {
        Question question = question();
        prepareJudgeCases(question);
        JudgeInfo judgeInfo = accepted();
        when(judgeManager.applyStrategy(any())).thenReturn(judgeInfo);

        assertEquals(JudgeOutcome.COMPLETED, judgeService.judgeClaimed(SUBMIT_ID));

        // 用例表里的输入原文和预期输出交给判题策略
        ArgumentCaptor<JudgeContext> context = ArgumentCaptor.forClass(JudgeContext.class);
        verify(judgeManager).applyStrategy(context.capture());
        assertEquals("1", context.getValue().getJudgeCases().getFirst().input());
        assertEquals(IntNode.valueOf(1), context.getValue().getJudgeCases().getFirst().expectedOutput());
        assertEquals(List.of("1"), context.getValue().getOutputList());
        verify(questionSubmitService).completeSubmissionAndUpdateStats(
                SUBMIT_ID,
                questionSubmit.getQuestionId(),
                JSONUtil.toJsonStr(judgeInfo),
                true);
    }

    @Test
    void judgeClaimedMarksSubmissionFailedWhenJudgingThrows() {
        prepareJudgeCases(question());
        when(judgeManager.applyStrategy(any())).thenThrow(new IllegalStateException("judge failed"));

        assertEquals(JudgeOutcome.FAILED, judgeService.judgeClaimed(SUBMIT_ID));

        verifyMarkedFailedWith(JudgeInfoMessageEnum.SYSTEM_ERROR.getValue());
        verify(questionSubmitService, never()).requeueRunningSubmission(anyLong());
    }

    @Test
    void judgeClaimedMarksSubmissionFailedOnErrorsToo() {
        // 例如判很深的嵌套数据时栈溢出：不判失败的话会一直是 RUNNING，被卡死回收后再判、再出错
        prepareJudgeCases(question());
        when(judgeManager.applyStrategy(any())).thenThrow(new StackOverflowError());

        assertEquals(JudgeOutcome.FAILED, judgeService.judgeClaimed(SUBMIT_ID));

        verifyMarkedFailedWith(JudgeInfoMessageEnum.SYSTEM_ERROR.getValue());
    }

    @Test
    void judgeClaimedFailsWhenTheQuestionHasNoCases() {
        Question question = question();
        when(judgeCaseDataService.deserialize(MOCKED_JUDGE_CASE_JSON)).thenReturn(new JudgeCaseConfig());
        when(questionJudgeCaseService.listByQuestionId(2L)).thenReturn(List.of());

        assertEquals(JudgeOutcome.FAILED, judgeService.judgeClaimed(SUBMIT_ID));

        verify(judgeManager, never()).applyStrategy(any());
        verifyMarkedFailedWith(JudgeInfoMessageEnum.SYSTEM_ERROR.getValue());
    }

    @Test
    void judgeClaimedRequeuesWhenSandboxGivesNoResult() {
        prepareJudgeCasesWithoutAnswer(question());
        JudgeServiceImpl service = withSandbox(unavailableSandbox());
        when(questionSubmitService.requeueRunningSubmission(SUBMIT_ID)).thenReturn(true);

        assertEquals(JudgeOutcome.REQUEUED, service.judgeClaimed(SUBMIT_ID));

        // 先通知调度器暂停，再退回排队（反过来的话，刚退回的提交可能马上又被领走），不写判题结果、不算统计
        InOrder order = inOrder(eventPublisher, questionSubmitService);
        order.verify(eventPublisher).publishEvent(new SandboxFailedEvent(SUBMIT_ID));
        order.verify(questionSubmitService).requeueRunningSubmission(SUBMIT_ID);
        verify(questionSubmitService, never()).updateStatusIfCurrent(anyLong(), any(), any(), any());
        verify(questionSubmitService, never()).completeSubmissionAndUpdateStats(anyLong(), anyLong(), any(), anyBoolean());
        verify(judgeManager, never()).applyStrategy(any());
    }

    @Test
    void judgeClaimedGivesUpAfterMaxAttempts() {
        questionSubmit.setJudgeAttempts(3);
        prepareJudgeCasesWithoutAnswer(question());
        JudgeServiceImpl service = withSandbox(unavailableSandbox());

        assertEquals(JudgeOutcome.GAVE_UP, service.judgeClaimed(SUBMIT_ID));

        verify(questionSubmitService, never()).requeueRunningSubmission(anyLong());
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(questionSubmitService).updateStatusIfCurrent(eq(SUBMIT_ID), eq(QuestionSubmitStatusEnum.RUNNING),
                eq(QuestionSubmitStatusEnum.FAILED), json.capture());
        String message = JSONUtil.toBean(json.getValue(), JudgeInfo.class).getMessage();
        assertTrue(message.startsWith(JudgeInfoMessageEnum.SYSTEM_ERROR.getValue() + "\n"), message);
        assertTrue(message.contains("3 次"), message);
    }

    private Question question() {
        Question question = new Question();
        question.setId(2L);
        question.setJudgeCase(MOCKED_JUDGE_CASE_JSON);
        when(questionService.getById(2L)).thenReturn(question);
        return question;
    }

    private static JudgeInfo accepted() {
        JudgeInfo judgeInfo = new JudgeInfo();
        judgeInfo.setMessage(JudgeInfoMessageEnum.ACCEPTED.getValue());
        return judgeInfo;
    }

    @Test
    void sandboxAvailableAsksTheSandboxAndTreatsErrorsAsDown() {
        CodeSandbox up = new CodeSandbox() {
            @Override
            public ExecuteCodeResponse executeCode(ExecuteCodeRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean isAvailable() {
                return true;
            }
        };
        assertTrue(withSandbox(up).sandboxAvailable());

        JudgeServiceImpl broken = spy(judgeService);
        doThrow(new IllegalStateException("没有这个 bean")).when(broken).createSandbox();
        assertFalse(broken.sandboxAvailable());
    }

    private static CodeSandbox unavailableSandbox() {
        return request -> {
            throw new SandboxUnavailableException("沙箱返回 HTTP 503");
        };
    }

    private JudgeServiceImpl withSandbox(CodeSandbox sandbox) {
        JudgeServiceImpl spy = spy(judgeService);
        doReturn(sandbox).when(spy).createSandbox();
        return spy;
    }

    private void verifyMarkedFailedWith(String message) {
        verify(questionSubmitService).updateStatusIfCurrent(
                eq(SUBMIT_ID),
                eq(QuestionSubmitStatusEnum.RUNNING),
                eq(QuestionSubmitStatusEnum.FAILED),
                argThat(json -> message.equals(JSONUtil.toBean(json, JudgeInfo.class).getMessage())));
    }

    /**
     * 一个用例：输入 "1"、预期输出 1。示例沙箱把每个用例输入的第一行当输出
     */
    private void prepareJudgeCases(Question question) {
        prepareJudgeCasesWithoutAnswer(question);
    }

    /**
     * 沙箱不可用时用不上预期输出，读预期输出的桩是宽松的
     */
    private void prepareJudgeCasesWithoutAnswer(Question question) {
        when(judgeCaseDataService.deserialize(question.getJudgeCase())).thenReturn(new JudgeCaseConfig());
        QuestionJudgeCase stored = new QuestionJudgeCase();
        stored.setInput("1");
        stored.setExpectedOutput("1");
        when(questionJudgeCaseService.listByQuestionId(question.getId())).thenReturn(List.of(stored));
        lenient().when(judgeCaseDataService.readValue("1")).thenReturn(IntNode.valueOf(1));
    }
}
