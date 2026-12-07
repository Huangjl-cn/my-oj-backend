package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.CompareQuestionVO;
import com.hjl.oj.model.vo.SolvedRecordVO;
import com.hjl.oj.model.vo.UserCardVO;
import com.hjl.oj.model.vo.UserHomeVO;
import com.hjl.oj.service.FriendService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.QuestionSubmitService;
import com.hjl.oj.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserHomeServiceImplTest {

    private static final long ME = 1L;

    private static final long HIM = 2L;

    private final UserService userService = mock(UserService.class);

    private final FriendService friendService = mock(FriendService.class);

    private final QuestionService questionService = mock(QuestionService.class);

    private final QuestionSubmitService submitService = mock(QuestionSubmitService.class);

    private final User me = user(ME);

    private final User him = user(HIM);

    private UserHomeServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new UserHomeServiceImpl();
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "friendService", friendService);
        ReflectionTestUtils.setField(service, "questionService", questionService);
        ReflectionTestUtils.setField(service, "questionSubmitService", submitService);
        when(userService.getById(ME)).thenReturn(me);
        when(userService.getById(HIM)).thenReturn(him);
        when(friendService.getCard(anyLong(), any())).thenAnswer(call -> {
            UserCardVO card = new UserCardVO();
            card.setId(call.getArgument(0));
            return card;
        });
        when(questionService.count(any(Wrapper.class))).thenReturn(3L);
        when(submitService.getSolvedRecord(anyLong())).thenReturn(new SolvedRecordVO());
        // 题库：1 简单、2 困难、3 中等、4 没标难度、5 简单；6 不在题库里
        when(questionService.list(any(Wrapper.class))).thenReturn(List.of(
                question(1L, "[\"easy\"]"), question(2L, "[\"hard\"]"), question(3L, "[\"medium\"]"),
                question(4L, "[\"数组\"]"), question(5L, "[\"简单\"]")));
        when(submitService.listSolvedQuestionIds(ME)).thenReturn(List.of(1L, 3L, 6L));
        when(submitService.listSolvedQuestionIds(HIM)).thenReturn(List.of(1L, 2L, 4L, 5L, 6L));
    }

    @Test
    void someoneElsesHomeHasTheirRecordAndHowWeCompare() {
        UserHomeVO home = service.getHome(HIM, me);

        assertFalse(home.getBanned());
        assertEquals(HIM, home.getCard().getId());
        assertEquals(3L, home.getAuthoredCount());
        assertTrue(home.getRecordPublic());
        assertNotNull(home.getRecord());
        // 题 6 不在题库里，不算
        assertEquals(1, home.getBothSolved());
        assertEquals(3, home.getTheirsOnly());
        assertEquals(1, home.getMineOnly());
    }

    @Test
    void aHiddenRecordIsOnlyForTheOwner() {
        him.setShowSolved(0);

        UserHomeVO home = service.getHome(HIM, me);
        assertFalse(home.getRecordPublic());
        assertNull(home.getRecord());
        assertNull(home.getTheirsOnly());
        assertEquals(3L, home.getAuthoredCount());

        UserHomeVO mine = service.getHome(HIM, him);
        assertNotNull(mine.getRecord());
        // 看自己不和自己比
        assertNull(mine.getBothSolved());
    }

    @Test
    void aBannedAccountShowsNothing() {
        him.setUserRole("ban");

        UserHomeVO home = service.getHome(HIM, me);

        assertTrue(home.getBanned());
        assertNull(home.getCard());
        verify(submitService, never()).getSolvedRecord(anyLong());
    }

    @Test
    void theirsOnlyGoesFromEasyToHardWithMyStatus() {
        when(submitService.questionStatuses(eq(ME), anyCollection())).thenReturn(Map.of(5L, "failed"));

        Page<CompareQuestionVO> page = service.compare(HIM, "theirs", 1, 20, me);

        assertEquals(3, page.getTotal());
        assertEquals(List.of(5L, 2L, 4L), page.getRecords().stream().map(CompareQuestionVO::getQuestionId).toList());
        assertEquals("failed", page.getRecords().getFirst().getMyStatus());
        assertEquals("", page.getRecords().get(1).getMyStatus());
    }

    @Test
    void bothAndMinePageThrough() {
        Page<CompareQuestionVO> both = service.compare(HIM, "both", 1, 20, me);
        assertEquals(List.of(1L), both.getRecords().stream().map(CompareQuestionVO::getQuestionId).toList());
        assertEquals("passed", both.getRecords().getFirst().getMyStatus());

        Page<CompareQuestionVO> theirsSecondPage = service.compare(HIM, "theirs", 2, 2, me);
        assertEquals(List.of(4L), theirsSecondPage.getRecords().stream()
                .map(CompareQuestionVO::getQuestionId).toList());

        Page<CompareQuestionVO> mine = service.compare(HIM, "mine", 1, 20, me);
        assertEquals(List.of(3L), mine.getRecords().stream().map(CompareQuestionVO::getQuestionId).toList());
    }

    @Test
    void comparingNeedsSomeoneElseWithAPublicRecord() {
        assertThrows(BusinessException.class, () -> service.compare(ME, "both", 1, 20, me));
        assertThrows(BusinessException.class, () -> service.compare(HIM, "everyone", 1, 20, me));

        him.setShowSolved(0);
        BusinessException hidden = assertThrows(BusinessException.class,
                () -> service.compare(HIM, "both", 1, 20, me));
        assertEquals("他没有公开做题记录", hidden.getMessage());
    }

    private static Question question(long id, String tags) {
        Question question = new Question();
        question.setId(id);
        question.setTitle("题" + id);
        question.setTags(tags);
        question.setSubmitNum(10);
        question.setAcceptedNum(5);
        return question;
    }

    private static User user(long id) {
        User user = new User();
        user.setId(id);
        user.setUserName("用户" + id);
        user.setUserRole("user");
        user.setShowSolved(1);
        return user;
    }
}
