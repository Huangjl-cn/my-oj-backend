package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.judge.queue.JudgeQueueStatus;
import com.hjl.oj.mapper.QuestionSubmitMapper;
import com.hjl.oj.mapper.UserQuestionStatusMapper;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.enums.QuestionSubmitStatusEnum;
import com.hjl.oj.service.QuestionService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collection;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 判题有了终态：状态、判题信息、结果列一条条件 SQL 写；写成了再记每人每题的状态
 */
@ExtendWith(MockitoExtension.class)
class QuestionSubmitServiceImplFinishTest {

    private static final Date SUBMIT_TIME = new Date(1_700_000_000_000L);

    @Mock
    private QuestionService questionService;

    @Mock
    private QuestionSubmitMapper questionSubmitMapper;

    @Mock
    private UserQuestionStatusMapper userQuestionStatusMapper;

    @Mock
    private JudgeQueueStatus judgeQueueStatus;

    @Captor
    private ArgumentCaptor<LambdaUpdateWrapper<QuestionSubmit>> update;

    @InjectMocks
    private QuestionSubmitServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), QuestionSubmit.class);
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "baseMapper", questionSubmitMapper);
        ReflectionTestUtils.setField(service, "transactionTemplate",
                new TransactionTemplate(mock(PlatformTransactionManager.class)));
    }

    @Test
    void anAcceptedSubmissionWritesItsColumnsAndRecordsTheFirstSolve() {
        when(questionSubmitMapper.update(isNull(), any())).thenReturn(1);
        // 这道题的提交里 id 不比它大的有 3 个：第 3 次才过
        when(questionSubmitMapper.selectCount(any())).thenReturn(3L);

        assertTrue(service.finishSubmission(submission(), QuestionSubmitStatusEnum.SUCCEED,
                "{\"message\":\"Accepted\",\"time\":12,\"memory\":2048}"));

        verify(questionSubmitMapper).update(isNull(), update.capture());
        Collection<Object> values = update.getValue().getParamNameValuePairs().values();
        assertTrue(values.containsAll(List.of(2, 1, 12, 2048, "ACCEPTED")), values.toString());
        verify(userQuestionStatusMapper).recordJudged(7L, 8L, 40L, SUBMIT_TIME, true, 3);
        // 判完推给提交人
        verify(judgeQueueStatus).finished(40L, 7L, QuestionSubmitStatusEnum.SUCCEED);
    }

    @Test
    void aWrongAnswerKeepsItsTimeButIsNotASolve() {
        when(questionSubmitMapper.update(isNull(), any())).thenReturn(1);

        assertTrue(service.finishSubmission(submission(), QuestionSubmitStatusEnum.SUCCEED,
                "{\"message\":\"Wrong Answer\\n用例: 2\",\"time\":30,\"memory\":4096}"));

        verify(questionSubmitMapper).update(isNull(), update.capture());
        Collection<Object> values = update.getValue().getParamNameValuePairs().values();
        assertTrue(values.containsAll(List.of(0, 30, 4096, "WRONG_ANSWER")), values.toString());
        verify(questionSubmitMapper, never()).selectCount(any());
        verify(userQuestionStatusMapper).recordJudged(7L, 8L, 40L, SUBMIT_TIME, false, null);
    }

    @Test
    void aSubmissionThatIsNoLongerRunningChangesNothing() {
        when(questionSubmitMapper.update(isNull(), any())).thenReturn(0);

        assertFalse(service.finishSubmission(submission(), QuestionSubmitStatusEnum.FAILED, "{\"message\":\"系统错误\"}"));

        verify(userQuestionStatusMapper, never()).recordJudged(anyLong(), anyLong(), anyLong(), any(), anyBoolean(), any());
    }

    @Test
    void onlyFinalStatusesFinishASubmission() {
        assertThrows(IllegalArgumentException.class,
                () -> service.finishSubmission(submission(), QuestionSubmitStatusEnum.WAITING, "{}"));
    }

    @Test
    void completingCountsTheQuestionToo() {
        QuestionSubmit submission = submission();
        when(questionSubmitMapper.update(isNull(), any())).thenReturn(1);
        when(questionSubmitMapper.selectCount(any())).thenReturn(1L);
        when(questionService.incrementJudgeCount(8L, true)).thenReturn(true);
        when(questionSubmitMapper.selectById(40L)).thenReturn(submission);

        assertSame(submission, service.completeSubmissionAndUpdateStats(submission, "{\"message\":\"Accepted\"}"));

        verify(questionService).incrementJudgeCount(8L, true);
    }

    @Test
    void completingASubmissionThatIsNoLongerRunningFails() {
        when(questionSubmitMapper.update(isNull(), any())).thenReturn(0);

        assertThrows(BusinessException.class,
                () -> service.completeSubmissionAndUpdateStats(submission(), "{\"message\":\"Accepted\"}"));
        verify(questionService, never()).incrementJudgeCount(anyLong(), anyBoolean());
    }

    private static QuestionSubmit submission() {
        QuestionSubmit submission = new QuestionSubmit();
        submission.setId(40L);
        submission.setUserId(7L);
        submission.setQuestionId(8L);
        submission.setCreateTime(SUBMIT_TIME);
        return submission;
    }
}
