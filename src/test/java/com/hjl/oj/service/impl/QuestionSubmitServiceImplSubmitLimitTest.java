package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.hjl.oj.account.AttemptCounter;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.judge.queue.SubmissionQueuedEvent;
import com.hjl.oj.mapper.QuestionSubmitMapper;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitAddRequest;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.service.QuestionService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 提交的上限：每人同时在排队或判题的个数、每分钟次数
 */
@ExtendWith(MockitoExtension.class)
class QuestionSubmitServiceImplSubmitLimitTest {

    @Mock
    private QuestionService questionService;

    @Mock
    private QuestionSubmitMapper questionSubmitMapper;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private QuestionSubmitServiceImpl questionSubmitService;

    private final User user = new User();

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), QuestionSubmit.class);
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(questionSubmitService, "baseMapper", questionSubmitMapper);
        ReflectionTestUtils.setField(questionSubmitService, "attemptCounter", new AttemptCounter());
        ReflectionTestUtils.setField(questionSubmitService, "maxActiveSubmissions", 2);
        ReflectionTestUtils.setField(questionSubmitService, "submissionsPerMinute", 3);
        user.setId(9L);
    }

    @Test
    void submissionGoesIntoTheQueueAndWakesTheDispatcher() {
        when(questionSubmitMapper.selectCount(any())).thenReturn(1L);
        when(questionSubmitMapper.insert(any(QuestionSubmit.class))).thenAnswer(invocation -> {
            invocation.<QuestionSubmit>getArgument(0).setId(77L);
            return 1;
        });

        assertEquals(77L, questionSubmitService.doQuestionSubmit(request(), user));

        verify(eventPublisher).publishEvent(new SubmissionQueuedEvent(77L));
    }

    @Test
    void tooManyActiveSubmissionsAreRejected() {
        when(questionSubmitMapper.selectCount(any())).thenReturn(2L);

        BusinessException e = assertThrows(BusinessException.class,
                () -> questionSubmitService.doQuestionSubmit(request(), user));

        assertEquals(ErrorCode.SUBMIT_RATE_LIMITED.getCode(), e.getCode());
        assertEquals("你还有 2 个提交在排队或判题，判完再交", e.getMessage());
        verify(questionSubmitMapper, never()).insert(any(QuestionSubmit.class));
    }

    @Test
    void tooManySubmissionsInAMinuteAreRejected() {
        when(questionSubmitMapper.selectCount(any())).thenReturn(0L);
        // 真的插入时 MyBatis-Plus 会分配 id
        when(questionSubmitMapper.insert(any(QuestionSubmit.class))).thenAnswer(invocation -> {
            invocation.<QuestionSubmit>getArgument(0).setId(1L);
            return 1;
        });
        for (int i = 0; i < 3; i++) {
            questionSubmitService.doQuestionSubmit(request(), user);
        }

        BusinessException e = assertThrows(BusinessException.class,
                () -> questionSubmitService.doQuestionSubmit(request(), user));

        assertEquals(ErrorCode.SUBMIT_RATE_LIMITED.getCode(), e.getCode());
        verify(questionSubmitMapper, times(3)).insert(any(QuestionSubmit.class));
    }

    private static QuestionSubmitAddRequest request() {
        QuestionSubmitAddRequest request = new QuestionSubmitAddRequest();
        request.setQuestionId(5L);
        request.setLanguage("cpp");
        request.setCode("int main() {}");
        return request;
    }
}
