package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hjl.oj.mapper.QuestionSubmitMapper;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitArchiveQueryRequest;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitGroupQueryRequest;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitGroupRow;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.QuestionSubmitGroupVO;
import com.hjl.oj.model.vo.QuestionSubmitVO;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.UserService;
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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 公开提交和按题目看：先在索引里排好这一页的 id，再按 id 取整行（不碰带代码的整行去排序、计数）
 */
@ExtendWith(MockitoExtension.class)
class QuestionSubmitServiceImplListQueryTest {

    @Mock
    private QuestionService questionService;

    @Mock
    private UserService userService;

    @Mock
    private QuestionSubmitMapper questionSubmitMapper;

    @InjectMocks
    private QuestionSubmitServiceImpl service;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "baseMapper", questionSubmitMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void archivePageSortsIdsFirstThenLoadsThoseRowsInTheSameOrder() {
        when(questionSubmitMapper.selectPage(any(), any())).thenAnswer(call -> {
            Page<QuestionSubmit> page = call.getArgument(0);
            page.setRecords(List.of(idOnly(30L), idOnly(10L), idOnly(20L)));
            page.setTotal(57);
            return page;
        });
        // 按 id 取回来的顺序和页面要的不一样
        when(questionSubmitMapper.selectByIds(any())).thenReturn(List.of(
                submission(10L, 100L, 2, "{\"message\":\"Accepted\"}"),
                submission(20L, 100L, 2, "{\"message\":\"Wrong Answer\"}"),
                submission(30L, 100L, 3, "{\"message\":\"系统错误\"}")));
        when(questionService.list(any(Wrapper.class))).thenReturn(List.of(question(100L, "两数之和")));
        when(userService.listByIds(anyCollection())).thenReturn(List.of());
        QuestionSubmitArchiveQueryRequest request = new QuestionSubmitArchiveQueryRequest();
        request.setPageSize(20);

        Page<QuestionSubmitVO> page = service.getQuestionSubmitArchiveVOPage(request, new User());

        assertEquals(List.of(30L, 10L, 20L), page.getRecords().stream().map(QuestionSubmitVO::getId).toList());
        assertEquals(List.of("failed", "accepted", "failed"),
                page.getRecords().stream().map(QuestionSubmitVO::getJudgeResult).toList());
        assertEquals("两数之和", page.getRecords().getFirst().getQuestionTitle());
        assertEquals(57, page.getTotal());
        ArgumentCaptor<QueryWrapper<QuestionSubmit>> wrapper = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(questionSubmitMapper).selectPage(any(), wrapper.capture());
        // 排序分页那一次只查 id，按 id 排（就是按提交时间）
        assertEquals("id", wrapper.getValue().getSqlSelect());
        assertTrue(wrapper.getValue().getSqlSegment().endsWith("ORDER BY id DESC"), wrapper.getValue().getSqlSegment());
    }

    @Test
    @SuppressWarnings("unchecked")
    void archivePageFiltersByTheResultColumn() {
        when(questionSubmitMapper.selectPage(any(), any())).thenAnswer(call -> call.getArgument(0));
        QuestionSubmitArchiveQueryRequest request = new QuestionSubmitArchiveQueryRequest();
        request.setJudgeResult("accepted");
        request.setSortField("judgeTime");
        request.setSortOrder("ascend");

        service.getQuestionSubmitArchiveVOPage(request, new User());

        ArgumentCaptor<QueryWrapper<QuestionSubmit>> wrapper = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(questionSubmitMapper).selectPage(any(), wrapper.capture());
        String sql = wrapper.getValue().getSqlSegment();
        assertTrue(sql.contains("accepted = 1"), sql);
        assertTrue(sql.endsWith("ORDER BY (timeMs IS NULL) ASC, timeMs ASC, id DESC"), sql);
    }

    @Test
    @SuppressWarnings("unchecked")
    void groupPageLoadsTheLatestSubmissionsAndTitlesOfThisPage() {
        when(questionSubmitMapper.selectQuestionGroupPage(any(), eq(""), isNull(), isNull(), isNull(),
                eq("ORDER BY latestSubmissionId DESC"))).thenAnswer(call -> {
            IPage<QuestionSubmitGroupRow> page = call.getArgument(0);
            page.setRecords(List.of(groupRow(100L, 30L, 12L, 2048L), groupRow(200L, 20L, null, null)));
            return page;
        });
        when(questionSubmitMapper.countQuestionGroup("", null, null, null)).thenReturn(2L);
        QuestionSubmit latestOfFirst = submission(30L, 100L, 3, "{\"message\":\"系统错误\"}");
        latestOfFirst.setLanguage("java");
        latestOfFirst.setCode("class Main {}");
        QuestionSubmit latestOfSecond = submission(20L, 200L, 2, "{\"message\":\"Accepted\"}");
        latestOfSecond.setLanguage("python");
        when(questionSubmitMapper.selectByIds(any())).thenReturn(List.of(latestOfSecond, latestOfFirst));
        when(questionService.list(any(Wrapper.class))).thenReturn(List.of(question(200L, "接雨水"),
                question(100L, "两数之和")));
        QuestionSubmitGroupQueryRequest request = new QuestionSubmitGroupQueryRequest();
        request.setPageSize(20);

        Page<QuestionSubmitGroupVO> page = service.getQuestionSubmitGroupVOPage(request, new User());

        assertEquals(2, page.getTotal());
        QuestionSubmitGroupVO first = page.getRecords().get(0);
        assertEquals(100L, first.getQuestionId());
        assertEquals("两数之和", first.getQuestionTitle());
        assertEquals(List.of("easy"), first.getQuestionTags());
        assertEquals(30L, first.getLatestSubmissionId());
        assertEquals("java", first.getLatestLanguage());
        assertEquals("class Main {}", first.getLatestCode());
        assertEquals("failed", first.getLatestResult());
        assertEquals(12L, first.getBestTime());
        assertEquals(2048L, first.getBestMemory());
        QuestionSubmitGroupVO second = page.getRecords().get(1);
        assertEquals("接雨水", second.getQuestionTitle());
        assertEquals("python", second.getLatestLanguage());
        assertEquals("accepted", second.getLatestResult());
        assertNull(second.getBestTime());
    }

    @Test
    void sortingByTimeIsSortingById() {
        assertEquals("ORDER BY id DESC", QuestionSubmitServiceImpl.buildArchiveOrderBy("createTime", "descend"));
        assertEquals("ORDER BY id ASC", QuestionSubmitServiceImpl.buildArchiveOrderBy("createTime", "ascend"));
        assertEquals("ORDER BY (memoryKb IS NULL) ASC, memoryKb DESC, id DESC",
                QuestionSubmitServiceImpl.buildArchiveOrderBy("judgeMemory", "descend"));
        assertEquals("ORDER BY latestSubmissionId ASC",
                QuestionSubmitServiceImpl.buildGroupOrderBy("latestSubmitTime", "ascend"));
        assertEquals("ORDER BY (bestTime IS NULL) ASC, bestTime ASC, latestSubmissionId DESC",
                QuestionSubmitServiceImpl.buildGroupOrderBy("bestTime", "ascend"));
        assertEquals("ORDER BY (bestMemory IS NULL) ASC, bestMemory DESC, latestSubmissionId DESC",
                QuestionSubmitServiceImpl.buildGroupOrderBy("bestMemory", "descend"));
    }

    private static QuestionSubmit idOnly(long id) {
        QuestionSubmit submission = new QuestionSubmit();
        submission.setId(id);
        return submission;
    }

    private static QuestionSubmit submission(long id, long questionId, int status, String judgeInfo) {
        QuestionSubmit submission = new QuestionSubmit();
        submission.setId(id);
        submission.setQuestionId(questionId);
        submission.setUserId(7L);
        submission.setStatus(status);
        submission.setJudgeInfo(judgeInfo);
        return submission;
    }

    private static Question question(long id, String title) {
        Question question = new Question();
        question.setId(id);
        question.setTitle(title);
        question.setTags("[\"easy\"]");
        return question;
    }

    private static QuestionSubmitGroupRow groupRow(long questionId, long latestId, Long bestTime, Long bestMemory) {
        QuestionSubmitGroupRow row = new QuestionSubmitGroupRow();
        row.setQuestionId(questionId);
        row.setLatestSubmissionId(latestId);
        row.setBestTime(bestTime);
        row.setBestMemory(bestMemory);
        return row;
    }
}
