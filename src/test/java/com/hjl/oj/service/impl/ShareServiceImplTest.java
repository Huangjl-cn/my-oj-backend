package com.hjl.oj.service.impl;

import cn.hutool.json.JSONUtil;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.model.dto.share.ShareRevokeRequest;
import com.hjl.oj.model.dto.share.ShareSendRequest;
import com.hjl.oj.model.dto.share.ShareStats;
import com.hjl.oj.model.entity.ContentShare;
import com.hjl.oj.model.entity.Friendship;
import com.hjl.oj.model.entity.Note;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionList;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ChatCardTypeEnum;
import com.hjl.oj.model.vo.ChatCardVO;
import com.hjl.oj.model.vo.DifficultyCountVO;
import com.hjl.oj.model.vo.ChatMessageVO;
import com.hjl.oj.model.vo.QuestionSubmitRankVO;
import com.hjl.oj.model.vo.ShareRecipientVO;
import com.hjl.oj.model.vo.ShareResultVO;
import com.hjl.oj.service.ChatService;
import com.hjl.oj.service.ContentShareService;
import com.hjl.oj.service.NoteService;
import com.hjl.oj.service.QuestionListService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.QuestionSubmitService;
import com.hjl.oj.service.RelationService;
import com.hjl.oj.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShareServiceImplTest {

    private static final long ME = 1L;

    private final ChatService chatService = mock(ChatService.class);

    private final ContentShareService contentShareService = mock(ContentShareService.class);

    private final QuestionService questionService = mock(QuestionService.class);

    private final QuestionSubmitService submitService = mock(QuestionSubmitService.class);

    private final NoteService noteService = mock(NoteService.class);

    private final QuestionListService listService = mock(QuestionListService.class);

    private final RelationService relationService = mock(RelationService.class);

    private final UserService userService = mock(UserService.class);

    private final User me = user(ME, "我");

    private ShareServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ShareServiceImpl();
        ReflectionTestUtils.setField(service, "chatService", chatService);
        ReflectionTestUtils.setField(service, "contentShareService", contentShareService);
        ReflectionTestUtils.setField(service, "questionService", questionService);
        ReflectionTestUtils.setField(service, "questionSubmitService", submitService);
        ReflectionTestUtils.setField(service, "noteService", noteService);
        ReflectionTestUtils.setField(service, "questionListService", listService);
        ReflectionTestUtils.setField(service, "relationService", relationService);
        ReflectionTestUtils.setField(service, "userService", userService);
        when(chatService.sendCard(anyLong(), any(), any(), any(), any(), anyBoolean(), any()))
                .thenReturn(new ChatMessageVO());
    }

    // region 发

    @Test
    void eachPersonGetsACardAndFailuresAreReportedOneByOne() {
        when(questionService.getVisibleQuestion(5L, me)).thenReturn(question(5L, 1));
        when(chatService.sendCard(eq(3L), any(), any(), any(), any(), anyBoolean(), any()))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN_ERROR, "第一条消息只能是文字"));

        List<ShareResultVO> results = service.send(request("question", 5L, List.of(2L, 3L, 2L), " 看看这题 "), me);

        assertEquals(2, results.size());
        assertTrue(results.get(0).getSuccess());
        assertFalse(results.get(1).getSuccess());
        assertEquals("第一条消息只能是文字", results.get(1).getError());
        ChatCardVO snapshot = sentSnapshot(2L);
        assertEquals("两数之和", snapshot.getTitle());
        verify(chatService).sendCard(eq(2L), eq(ChatCardTypeEnum.QUESTION), eq(5L), anyString(), eq("看看这题"),
                eq(false), eq(me));
    }

    @Test
    void questionsWaitingForReviewCannotBeShared() {
        when(questionService.getVisibleQuestion(5L, me)).thenReturn(question(5L, 0));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.send(request("question", 5L, List.of(2L), null), me));

        assertEquals("题目还没通过审核，不能分享", error.getMessage());
        verify(chatService, never()).sendCard(anyLong(), any(), any(), any(), any(), anyBoolean(), any());
    }

    @Test
    void aSolutionNeedsOne() {
        Question question = question(5L, 1);
        question.setAnswer(" ");
        when(questionService.getVisibleQuestion(5L, me)).thenReturn(question);

        assertThrows(BusinessException.class, () -> service.send(request("solution", 5L, List.of(2L), null), me));
    }

    @Test
    void myNoteGoesOutWithAccessAndItsQuestion() {
        Note note = new Note();
        note.setId(9L);
        note.setUserId(ME);
        note.setTitle("双指针");
        note.setQuestionId(5L);
        when(noteService.getById(9L)).thenReturn(note);
        when(questionService.getById(5L)).thenReturn(question(5L, 1));

        service.send(request("note", 9L, List.of(2L), null), me);

        verify(chatService).sendCard(eq(2L), eq(ChatCardTypeEnum.NOTE), eq(9L), anyString(), isNull(), eq(true),
                eq(me));
        ChatCardVO snapshot = sentSnapshot(2L);
        assertEquals("双指针", snapshot.getTitle());
        assertEquals("两数之和", snapshot.getQuestionTitle());
        assertEquals("我", snapshot.getAuthorName());
    }

    @Test
    void someoneElsesNoteCannotBeShared() {
        Note note = new Note();
        note.setId(9L);
        note.setUserId(2L);
        when(noteService.getById(9L)).thenReturn(note);

        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), assertThrows(BusinessException.class,
                () -> service.send(request("note", 9L, List.of(3L), null), me)).getCode());
    }

    @Test
    void officialListsNeedNoAccessButOthersListsCannotBeShared() {
        when(listService.getReadable(30L, me)).thenReturn(list(30L, 9L, "official"));
        service.send(request("list", 30L, List.of(2L), null), me);
        verify(chatService).sendCard(eq(2L), eq(ChatCardTypeEnum.LIST), eq(30L), anyString(), isNull(), eq(false),
                eq(me));

        // 好友分享给我的题单不能再转给别人
        when(listService.getReadable(31L, me)).thenReturn(list(31L, 2L, "custom"));
        assertEquals(ErrorCode.NO_AUTH_ERROR.getCode(), assertThrows(BusinessException.class,
                () -> service.send(request("list", 31L, List.of(3L), null), me)).getCode());
    }

    @Test
    void myFavoritesAreNamedAfterMe() {
        User hua = user(ME, "小华");
        when(listService.getReadable(11L, hua)).thenReturn(list(11L, ME, "favorite"));

        service.send(request("list", 11L, List.of(2L), null), hua);

        assertEquals("小华的收藏", sentSnapshot(2L).getTitle());
    }

    @Test
    void anAcceptedSubmissionCarriesItsNumbersAndRank() {
        QuestionSubmit submission = submission(2, "{\"message\":\"Accepted\",\"time\":12,\"memory\":3000}");
        when(submitService.getById(70L)).thenReturn(submission);
        when(questionService.getVisibleQuestion(5L, me)).thenReturn(question(5L, 1));
        QuestionSubmitRankVO rank = new QuestionSubmitRankVO();
        rank.setTimeTotal(4L);
        rank.setTimeBeaten(3L);
        when(submitService.getQuestionSubmitRank(70L)).thenReturn(rank);
        when(userService.getById(2L)).thenReturn(user(2L, "小明"));

        service.send(request("submission", 70L, List.of(2L), null), me);

        ChatCardVO snapshot = sentSnapshot(2L);
        assertEquals("accepted", snapshot.getJudgeResult());
        assertEquals("通过", snapshot.getJudgeText());
        assertEquals(12L, snapshot.getTime());
        assertEquals(3000L, snapshot.getMemory());
        assertEquals("java", snapshot.getLanguage());
        assertEquals(75.0, snapshot.getBeatPercent());
        assertEquals("小明", snapshot.getAuthorName());
    }

    @Test
    void aWrongAnswerHasNoRankAndJudgingCannotBeShared() {
        when(questionService.getVisibleQuestion(5L, me)).thenReturn(question(5L, 1));
        when(submitService.getById(70L)).thenReturn(submission(2, "{\"message\":\"Wrong Answer\\n第 3 个用例\"}"));

        service.send(request("submission", 70L, List.of(2L), null), me);

        ChatCardVO snapshot = sentSnapshot(2L);
        assertEquals("wrong_answer", snapshot.getJudgeResult());
        assertNull(snapshot.getBeatPercent());
        verify(submitService, never()).getQuestionSubmitRank(anyLong());

        when(submitService.getById(71L)).thenReturn(submission(1, "{}"));
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.send(request("submission", 71L, List.of(2L), null), me));
        assertEquals("还在判题，判完再分享", error.getMessage());
    }

    @Test
    void statsAreCountedOnTheServer() {
        DifficultyCountVO byDifficulty = new DifficultyCountVO();
        byDifficulty.setAll(12);
        byDifficulty.setEasy(7);
        byDifficulty.setMedium(4);
        byDifficulty.setHard(1);
        List<Integer> calendar = new ArrayList<>(Collections.nCopies(84, 0));
        calendar.set(83, 2);
        when(submitService.getShareStats(me)).thenReturn(new ShareStats(12, 3, 2, 9, List.of(0, 1, 2, 0, 3, 1, 2),
                byDifficulty, "2026-12-09", calendar));

        service.send(request("stats", null, List.of(2L), null), me);

        verify(chatService).sendCard(eq(2L), eq(ChatCardTypeEnum.STATS), isNull(), anyString(), isNull(), eq(false),
                eq(me));
        ChatCardVO snapshot = sentSnapshot(2L);
        assertEquals(12, snapshot.getSolved());
        assertEquals(3, snapshot.getStreak());
        assertEquals(2, snapshot.getWeekSolved());
        assertEquals(9, snapshot.getWeekSubmits());
        assertEquals(7, snapshot.getWeekDays().size());
        assertEquals(7, snapshot.getSolvedByDifficulty().getEasy());
        assertEquals(1, snapshot.getSolvedByDifficulty().getHard());
        assertEquals("2026-12-09", snapshot.getStatsDate());
        assertEquals(84, snapshot.getCalendarDays().size());
        assertEquals(2, snapshot.getCalendarDays().get(83));
    }

    @Test
    void requestsAreChecked() {
        assertThrows(BusinessException.class, () -> service.send(request("video", 5L, List.of(2L), null), me));
        assertThrows(BusinessException.class, () -> service.send(request("question", 5L, List.of(), null), me));
        List<Long> tooMany = LongStream.rangeClosed(2, 22).boxed().toList();
        assertEquals("一次最多发给 20 个人", assertThrows(BusinessException.class,
                () -> service.send(request("question", 5L, tooMany, null), me)).getMessage());
        assertEquals("附言最多 200 字", assertThrows(BusinessException.class,
                () -> service.send(request("question", 5L, List.of(2L), "字".repeat(201)), me)).getMessage());
    }

    // endregion

    // region 分享给了谁、收回

    @Test
    void recipientsAreTheFriendsWhoCanStillRead() {
        Note note = new Note();
        note.setId(9L);
        note.setUserId(ME);
        when(noteService.getById(9L)).thenReturn(note);
        when(contentShareService.recipients("note", 9L, ME)).thenReturn(List.of(share(2L), share(3L)));
        Friendship friendship = new Friendship();
        friendship.setRemark("同桌");
        when(relationService.friendships(eq(ME), anyCollection())).thenReturn(Map.of(2L, friendship));
        when(userService.listByIds(anyCollection())).thenReturn(List.of(user(2L, "小明"), user(3L, "小红")));

        List<ShareRecipientVO> recipients = service.listRecipients("note", 9L, me);

        assertEquals(1, recipients.size());
        assertEquals("小明", recipients.get(0).getUserName());
        assertEquals("同桌", recipients.get(0).getRemark());
    }

    @Test
    void onlyTheAuthorCanTakeBackAShare() {
        when(listService.getById(40L)).thenReturn(list(40L, ME, "custom"));
        ShareRevokeRequest request = new ShareRevokeRequest();
        request.setType("list");
        request.setId(40L);
        request.setUserId(2L);

        assertTrue(service.revoke(request, me));
        verify(contentShareService).revoke("list", 40L, ME, 2L);

        when(listService.getById(41L)).thenReturn(list(41L, 2L, "custom"));
        request.setId(41L);
        assertThrows(BusinessException.class, () -> service.revoke(request, me));
        // 题目卡片没有权限可收
        request.setType("question");
        assertThrows(BusinessException.class, () -> service.revoke(request, me));
    }

    // endregion

    private ChatCardVO sentSnapshot(long userId) {
        ArgumentCaptor<String> data = ArgumentCaptor.forClass(String.class);
        verify(chatService).sendCard(eq(userId), any(), any(), data.capture(), any(), anyBoolean(), any());
        return JSONUtil.toBean(data.getValue(), ChatCardVO.class);
    }

    private static ShareSendRequest request(String type, Long id, List<Long> userIds, String message) {
        ShareSendRequest request = new ShareSendRequest();
        request.setType(type);
        request.setId(id);
        request.setUserIds(userIds);
        request.setMessage(message);
        return request;
    }

    private static Question question(long id, int reviewStatus) {
        Question question = new Question();
        question.setId(id);
        question.setTitle("两数之和");
        question.setTags("[\"简单\",\"数组\"]");
        question.setAnswer("先排序");
        question.setReviewStatus(reviewStatus);
        return question;
    }

    private static QuestionSubmit submission(int status, String judgeInfo) {
        QuestionSubmit submission = new QuestionSubmit();
        submission.setId(70L);
        submission.setQuestionId(5L);
        submission.setUserId(2L);
        submission.setLanguage("java");
        submission.setStatus(status);
        submission.setJudgeInfo(judgeInfo);
        return submission;
    }

    private static QuestionList list(long id, long userId, String type) {
        QuestionList list = new QuestionList();
        list.setId(id);
        list.setUserId(userId);
        list.setType(type);
        list.setTitle("favorite".equals(type) ? "我的收藏" : "题单" + id);
        return list;
    }

    private static ContentShare share(long userId) {
        ContentShare share = new ContentShare();
        share.setUserId(userId);
        share.setCreateTime(new Date());
        return share;
    }

    private static User user(long id, String name) {
        User user = new User();
        user.setId(id);
        user.setUserName(name);
        return user;
    }
}
