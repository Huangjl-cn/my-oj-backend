package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.vo.QuestionTagVO;
import com.hjl.oj.model.vo.QuestionVO;
import com.hjl.oj.service.QuestionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 题库列表只取要用的列；标签统计存在内存里，题库变了才重算
 */
class QuestionServiceImplListTest {

    private QuestionServiceImpl service;

    @BeforeEach
    void setUp() {
        service = spy(new QuestionServiceImpl());
    }

    @Test
    void listsReadOnlyTheColumnsTheyShow() {
        List<String> columns = List.of(QuestionService.LIST_COLUMNS);
        assertTrue(columns.containsAll(List.of("id", "userId", "title", "tags", "submitNum", "acceptedNum",
                "reviewStatus", "reviewMessage", "createTime", "updateTime")), columns.toString());
        for (String heavy : List.of("content", "answer", "judgeCase", "judgeConfig", "standardCode")) {
            assertFalse(columns.contains(heavy), heavy);
        }

        // 没取的列是 null，转 VO 时不出错
        Question partial = new Question();
        partial.setId(1L);
        partial.setTitle("两数之和");
        QuestionVO vo = QuestionVO.objToVo(partial);
        assertEquals("两数之和", vo.getTitle());
        assertNull(vo.getTags());
        assertNull(vo.getJudgeConfig());
        assertNull(vo.getContent());
    }

    @Test
    void tagStatsAreCountedOnceUntilTheQuestionsChange() {
        doReturn(List.of(question("[\"数组\",\"简单\"]"), question("[\"数组\"]"))).when(service).list(any(Wrapper.class));

        List<QuestionTagVO> tags = service.listTagStats();
        service.listTagStats();

        assertEquals("数组", tags.getFirst().getTag());
        assertEquals(2, tags.getFirst().getCount());
        verify(service, times(1)).list(any(Wrapper.class));
        // 存起来的不能被调用方改掉
        assertThrows(UnsupportedOperationException.class, () -> tags.add(new QuestionTagVO("链表", 1)));

        service.clearTagStats();
        service.listTagStats();
        verify(service, times(2)).list(any(Wrapper.class));
    }

    @Test
    void aChangeWhileCountingIsNotKept() {
        doAnswer(call -> {
            // 算到一半有人改了题
            service.clearTagStats();
            return List.of(question("[\"数组\"]"));
        }).doReturn(List.of(question("[\"链表\"]"))).when(service).list(any(Wrapper.class));

        service.listTagStats();
        assertEquals("链表", service.listTagStats().getFirst().getTag());
        service.listTagStats();

        verify(service, times(2)).list(any(Wrapper.class));
    }

    @Test
    void insideATransactionTheStatsAreClearedAgainAfterCommit() {
        doReturn(List.of(question("[\"数组\"]"))).when(service).list(any(Wrapper.class));
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.clearTagStats();
            // 提交之前，别的请求按旧数据算了一遍
            service.listTagStats();
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            service.listTagStats();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        verify(service, times(2)).list(any(Wrapper.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void imageChecksReadOnlyTheAuthorAndReviewStatus() {
        ArgumentCaptor<Wrapper<Question>> query = ArgumentCaptor.forClass(Wrapper.class);
        doReturn(null).when(service).getOne(query.capture());

        assertNull(service.getForVisibility(5L));

        assertEquals("id,userId,reviewStatus", ((QueryWrapper<Question>) query.getValue()).getSqlSelect());
    }

    private static Question question(String tags) {
        Question question = new Question();
        question.setTags(tags);
        return question;
    }
}
