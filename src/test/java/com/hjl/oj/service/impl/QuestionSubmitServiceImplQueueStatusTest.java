package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.mapper.QuestionSubmitMapper;
import com.hjl.oj.mapper.UserQuestionStatusMapper;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.vo.QuestionSubmitQueueStatusVO;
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

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuestionSubmitServiceImplQueueStatusTest {

    @Mock
    private QuestionService questionService;

    @Mock
    private QuestionSubmitMapper questionSubmitMapper;

    @Mock
    private UserQuestionStatusMapper userQuestionStatusMapper;

    @Captor
    private ArgumentCaptor<QueryWrapper<QuestionSubmit>> queryWrapperCaptor;

    @Captor
    private ArgumentCaptor<LambdaUpdateWrapper<QuestionSubmit>> updateWrapperCaptor;

    @InjectMocks
    private QuestionSubmitServiceImpl questionSubmitService;

    @BeforeAll
    static void initTableInfo() {
        // LambdaUpdateWrapper 解析方法引用需要实体的 TableInfo 缓存，单测无 MP 启动流程，手动初始化
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                QuestionSubmit.class);
    }

    @BeforeEach
    void setUp() {
        // ServiceImpl 的 baseMapper 是泛型字段（擦除后为 Object），Mockito 无法按类型注入，需手动反射注入
        ReflectionTestUtils.setField(questionSubmitService, "baseMapper", questionSubmitMapper);
        ReflectionTestUtils.setField(questionSubmitService, "transactionTemplate",
                new TransactionTemplate(mock(PlatformTransactionManager.class)));
    }

    @Test
    void queueStatusCountsWaitingAheadBySubmissionOrder() {
        // 待判题提交：前方人数 = 比本人 id 小的 WAITING 数（两次 selectCount 依次为队列总长、前方人数）
        QuestionSubmit submit = waitingSubmit(20L);
        when(questionSubmitMapper.selectById(20L)).thenReturn(submit);
        when(questionSubmitMapper.selectCount(any())).thenReturn(5L, 3L);

        QuestionSubmitQueueStatusVO queueStatusVO = questionSubmitService.getQuestionSubmitQueueStatus(20L);

        assertEquals(20L, queueStatusVO.getSubmissionId());
        assertEquals(0, queueStatusVO.getStatus());
        assertEquals(5L, queueStatusVO.getQueueLength());
        assertEquals(3L, queueStatusVO.getAheadCount());
    }

    @Test
    void queueStatusZeroAheadWhenNotWaiting() {
        // 已判题完成：不在队列中，前方人数为 0，仅查询一次队列总长
        QuestionSubmit submit = waitingSubmit(21L);
        submit.setStatus(2);
        when(questionSubmitMapper.selectById(21L)).thenReturn(submit);
        when(questionSubmitMapper.selectCount(any())).thenReturn(2L);

        QuestionSubmitQueueStatusVO queueStatusVO = questionSubmitService.getQuestionSubmitQueueStatus(21L);

        assertEquals(2, queueStatusVO.getStatus());
        assertEquals(2L, queueStatusVO.getQueueLength());
        assertEquals(0L, queueStatusVO.getAheadCount());
    }

    @Test
    void queueStatusThrowsWhenSubmissionNotFound() {
        when(questionSubmitMapper.selectById(99L)).thenReturn(null);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> questionSubmitService.getQuestionSubmitQueueStatus(99L));

        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), exception.getCode());
    }

    @Test
    void getNextWaitingSubmissionReadsOldestWaitingIdOnly() {
        // 队头读取只取 id 且 LIMIT 1，避免读出大字段 code，也不受并发插入影响
        QuestionSubmit head = waitingSubmit(7L);
        when(questionSubmitMapper.selectOne(any())).thenReturn(head);

        QuestionSubmit next = questionSubmitService.getNextWaitingSubmission();

        assertEquals(7L, next.getId());
        verify(questionSubmitMapper).selectOne(queryWrapperCaptor.capture());
        assertEquals("id", queryWrapperCaptor.getValue().getSqlSelect());
        assertTrue(queryWrapperCaptor.getValue().getSqlSegment().contains("LIMIT 1"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void recoverStaleRunningSubmissionsFailsExhaustedOnesAndRequeuesTheRest() {
        // 派满次数的先查出来、一条条判失败（结果列和每人每题的状态跟着写）；其余的一条 SQL 重新排队
        QuestionSubmit exhausted = new QuestionSubmit();
        exhausted.setId(30L);
        exhausted.setUserId(7L);
        exhausted.setQuestionId(8L);
        exhausted.setCreateTime(new Date(1_000L));
        when(questionSubmitMapper.selectList(any(Wrapper.class))).thenReturn(List.of(exhausted));
        when(questionSubmitMapper.update(isNull(), any())).thenReturn(1).thenReturn(3);
        Date staleThreshold = new Date(System.currentTimeMillis() - 600_000L);

        int[] recovered = questionSubmitService.recoverStaleRunningSubmissions(staleThreshold, 3, "{\"message\":\"系统错误\"}");

        assertArrayEquals(new int[]{3, 1}, recovered);
        ArgumentCaptor<Wrapper<QuestionSubmit>> listWrapper = ArgumentCaptor.forClass(Wrapper.class);
        verify(questionSubmitMapper).selectList(listWrapper.capture());
        String exhaustedSql = listWrapper.getValue().getSqlSegment();
        // 单元测试里没有应用的 MyBatis 配置，列名会被转成下划线（judge_attempts），线上是 judgeAttempts
        assertTrue(exhaustedSql.matches("(?s).*(judgeAttempts|judge_attempts) >=.*"), exhaustedSql);
        verify(questionSubmitMapper, times(2)).update(isNull(), updateWrapperCaptor.capture());
        LambdaUpdateWrapper<QuestionSubmit> fail = updateWrapperCaptor.getAllValues().get(0);
        assertTrue(fail.getSqlSet().matches("(?s).*(judgeInfo|judge_info)=.*"), fail.getSqlSet());
        assertTrue(fail.getParamNameValuePairs().containsValue("SYSTEM_ERROR"), fail.getParamNameValuePairs().toString());
        verify(userQuestionStatusMapper).recordJudged(7L, 8L, 30L, new Date(1_000L), false, null);
        String requeueSql = updateWrapperCaptor.getAllValues().get(1).getSqlSegment();
        assertTrue(requeueSql.matches("(?s).*(judgeAttempts|judge_attempts) <.*"), requeueSql);
    }

    @Test
    @SuppressWarnings("unchecked")
    void recoverStaleRunningSubmissionsKeepsGoingWhenOneCannotBeFailed() {
        // 第一条写不进去（比如这一行有问题），第二条照样判失败，其余的照样重新排队
        QuestionSubmit broken = new QuestionSubmit();
        broken.setId(31L);
        broken.setUserId(7L);
        broken.setQuestionId(8L);
        QuestionSubmit fine = new QuestionSubmit();
        fine.setId(32L);
        fine.setUserId(7L);
        fine.setQuestionId(9L);
        when(questionSubmitMapper.selectList(any(Wrapper.class))).thenReturn(List.of(broken, fine));
        when(questionSubmitMapper.update(isNull(), any()))
                .thenThrow(new IllegalStateException("写不进去"))
                .thenReturn(1)
                .thenReturn(3);

        int[] recovered = questionSubmitService.recoverStaleRunningSubmissions(new Date(), 3, "{\"message\":\"系统错误\"}");

        assertArrayEquals(new int[]{3, 1}, recovered);
        verify(userQuestionStatusMapper).recordJudged(7L, 9L, 32L, null, false, null);
        verify(questionSubmitMapper, times(3)).update(isNull(), any());
    }

    private QuestionSubmit waitingSubmit(long id) {
        QuestionSubmit questionSubmit = new QuestionSubmit();
        questionSubmit.setId(id);
        questionSubmit.setStatus(0);
        return questionSubmit;
    }
}
