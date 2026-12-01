package com.hjl.oj.judge;

import cn.hutool.json.JSONUtil;
import com.fasterxml.jackson.databind.node.IntNode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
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
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

    @InjectMocks
    private JudgeServiceImpl judgeService;

    private QuestionSubmit questionSubmit;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(judgeService, "type", "example");
        questionSubmit = new QuestionSubmit();
        questionSubmit.setId(SUBMIT_ID);
        questionSubmit.setQuestionId(2L);
        questionSubmit.setLanguage("java");
        questionSubmit.setCode("class Main {} ");
        questionSubmit.setStatus(QuestionSubmitStatusEnum.WAITING.getValue());
        when(questionSubmitService.getById(SUBMIT_ID)).thenReturn(questionSubmit);
    }

    @Test
    void processSubmissionStopsWhenSubmissionWasAlreadyClaimed() {
        when(questionSubmitService.updateStatusIfCurrent(
                SUBMIT_ID,
                QuestionSubmitStatusEnum.WAITING,
                QuestionSubmitStatusEnum.RUNNING,
                null)).thenReturn(false);

        // 抢占失败是重复派发时的正常竞争，静默返回 null 而不是抛异常
        assertNull(judgeService.processSubmission(SUBMIT_ID));

        verify(questionService, never()).getById(any());
        verify(judgeManager, never()).applyStrategy(any());
    }

    @Test
    void processSubmissionMarksSubmissionFailedWhenJudgingThrows() {
        Question question = new Question();
        question.setId(2L);
        question.setJudgeCase(MOCKED_JUDGE_CASE_JSON);
        prepareJudgeCases(question);
        when(questionService.getById(2L)).thenReturn(question);
        when(questionSubmitService.updateStatusIfCurrent(
                SUBMIT_ID,
                QuestionSubmitStatusEnum.WAITING,
                QuestionSubmitStatusEnum.RUNNING,
                null)).thenReturn(true);
        when(judgeManager.applyStrategy(any())).thenThrow(new IllegalStateException("judge failed"));
        when(questionSubmitService.updateStatusIfCurrent(
                eq(SUBMIT_ID),
                eq(QuestionSubmitStatusEnum.RUNNING),
                eq(QuestionSubmitStatusEnum.FAILED),
                any())).thenReturn(true);

        assertThrows(IllegalStateException.class, () -> judgeService.processSubmission(SUBMIT_ID));

        verify(questionSubmitService).updateStatusIfCurrent(
                eq(SUBMIT_ID),
                eq(QuestionSubmitStatusEnum.RUNNING),
                eq(QuestionSubmitStatusEnum.FAILED),
                argThat(json -> {
                    JudgeInfo judgeInfo = JSONUtil.toBean(json, JudgeInfo.class);
                    return JudgeInfoMessageEnum.SYSTEM_ERROR.getValue().equals(judgeInfo.getMessage());
                }));
    }

    @Test
    void processSubmissionMarksSubmissionSucceedAfterJudgingCompletes() {
        Question question = new Question();
        question.setId(2L);
        question.setJudgeCase(MOCKED_JUDGE_CASE_JSON);
        prepareJudgeCases(question);
        when(questionService.getById(2L)).thenReturn(question);
        when(questionSubmitService.updateStatusIfCurrent(
                SUBMIT_ID,
                QuestionSubmitStatusEnum.WAITING,
                QuestionSubmitStatusEnum.RUNNING,
                null)).thenReturn(true);
        JudgeInfo judgeInfo = new JudgeInfo();
        judgeInfo.setMessage(JudgeInfoMessageEnum.ACCEPTED.getValue());
        when(judgeManager.applyStrategy(any())).thenReturn(judgeInfo);
        when(questionSubmitService.completeSubmissionAndUpdateStats(
                SUBMIT_ID,
                questionSubmit.getQuestionId(),
                JSONUtil.toJsonStr(judgeInfo),
                true)).thenReturn(questionSubmit);

        QuestionSubmit result = judgeService.processSubmission(SUBMIT_ID);

        assertEquals(questionSubmit, result);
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
    void processSubmissionFailsWhenTheQuestionHasNoCases() {
        Question question = new Question();
        question.setId(2L);
        question.setJudgeCase(MOCKED_JUDGE_CASE_JSON);
        when(judgeCaseDataService.deserialize(MOCKED_JUDGE_CASE_JSON)).thenReturn(new JudgeCaseConfig());
        when(questionJudgeCaseService.listByQuestionId(2L)).thenReturn(List.of());
        when(questionService.getById(2L)).thenReturn(question);
        when(questionSubmitService.updateStatusIfCurrent(
                SUBMIT_ID,
                QuestionSubmitStatusEnum.WAITING,
                QuestionSubmitStatusEnum.RUNNING,
                null)).thenReturn(true);
        when(questionSubmitService.updateStatusIfCurrent(
                eq(SUBMIT_ID),
                eq(QuestionSubmitStatusEnum.RUNNING),
                eq(QuestionSubmitStatusEnum.FAILED),
                any())).thenReturn(true);

        assertThrows(BusinessException.class, () -> judgeService.processSubmission(SUBMIT_ID));

        verify(judgeManager, never()).applyStrategy(any());
    }

    /**
     * 一个用例：输入 "1"、预期输出 1。示例沙箱把每个用例输入的第一行当输出
     */
    private void prepareJudgeCases(Question question) {
        when(judgeCaseDataService.deserialize(question.getJudgeCase())).thenReturn(new JudgeCaseConfig());
        QuestionJudgeCase stored = new QuestionJudgeCase();
        stored.setInput("1");
        stored.setExpectedOutput("1");
        when(questionJudgeCaseService.listByQuestionId(question.getId())).thenReturn(List.of(stored));
        when(judgeCaseDataService.readValue("1")).thenReturn(IntNode.valueOf(1));
    }
}
