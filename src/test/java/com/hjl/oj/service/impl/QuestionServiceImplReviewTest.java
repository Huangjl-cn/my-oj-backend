package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.model.dto.question.QuestionQueryRequest;
import com.hjl.oj.model.dto.question.QuestionReviewRequest;
import com.hjl.oj.model.dto.question.QuestionStarterCodeSaveRequest;
import com.hjl.oj.model.entity.Notification;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionStarterCode;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.QuestionReviewStatusEnum;
import com.hjl.oj.service.NotificationService;
import com.hjl.oj.service.QuestionStarterCodeService;
import com.hjl.oj.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuestionServiceImplReviewTest {

    private static final int PENDING = QuestionReviewStatusEnum.PENDING.getValue();

    private static final int APPROVED = QuestionReviewStatusEnum.APPROVED.getValue();

    private static final int REJECTED = QuestionReviewStatusEnum.REJECTED.getValue();

    private final UserService userService = mock(UserService.class);

    private final QuestionStarterCodeService starterCodeService = mock(QuestionStarterCodeService.class);

    private final NotificationService notificationService = mock(NotificationService.class);

    private final User author = user(1L);

    private final User someoneElse = user(2L);

    private final User admin = user(3L);

    private QuestionServiceImpl service;

    @BeforeEach
    void setUp() {
        service = spy(new QuestionServiceImpl());
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "questionStarterCodeService", starterCodeService);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        when(userService.isAdmin(admin)).thenReturn(true);
    }

    // region 谁看得到

    @Test
    void approvedQuestionsAreForEveryoneOthersOnlyForTheAuthorAndAdmins() {
        assertTrue(service.isVisibleTo(question(APPROVED), null));
        assertTrue(service.isVisibleTo(question(APPROVED), someoneElse));
        for (int status : new int[]{PENDING, REJECTED}) {
            assertFalse(service.isVisibleTo(question(status), null));
            assertFalse(service.isVisibleTo(question(status), someoneElse));
            assertTrue(service.isVisibleTo(question(status), author));
            assertTrue(service.isVisibleTo(question(status), admin));
        }
        assertFalse(service.isVisibleTo(null, admin));
    }

    @Test
    void questionsSomeoneCannotSeeLookMissing() {
        Question pending = question(PENDING);
        doReturn(pending).when(service).getById(10L);
        doReturn(null).when(service).getById(11L);

        assertSame(pending, service.getVisibleQuestion(10L, author));
        assertNotFound(() -> service.getVisibleQuestion(10L, someoneElse));
        assertNotFound(() -> service.getVisibleQuestion(11L, admin));
    }

    @Test
    void theQuestionBankOnlyListsTheRequestedReviewStatus() {
        QuestionQueryRequest request = new QuestionQueryRequest();
        request.setReviewStatus(APPROVED);

        assertTrue(service.getQueryWrapper(request).getSqlSegment().contains("reviewStatus"));
        assertFalse(service.getQueryWrapper(new QuestionQueryRequest()).getSqlSegment().contains("reviewStatus"));
    }

    // endregion

    // region 发题、改题

    @Test
    void adminsPublishDirectlyOthersWaitForReview() {
        Question byAdmin = new Question();
        service.initReview(byAdmin, admin);
        assertEquals(APPROVED, byAdmin.getReviewStatus());
        assertEquals(admin.getId(), byAdmin.getReviewerId());

        Question byUser = new Question();
        service.initReview(byUser, author);
        assertEquals(PENDING, byUser.getReviewStatus());
        assertNull(byUser.getReviewerId());
    }

    @Test
    void changingOnlyTheTagsOfAnApprovedQuestionNeedsNoReview() {
        Question update = new Question();
        update.setTags("[\"数组\",\"easy\"]");
        update.setTitle("两数之和");
        update.setJudgeCase("{\"inputDefinitions\":[]}");

        assertFalse(service.reviewAfterEdit(question(APPROVED), update, null, null, false, author));
        assertNull(update.getReviewStatus());
    }

    @Test
    void changingTheStatementOrCasesOfAnApprovedQuestionNeedsReviewAgain() {
        Question titled = new Question();
        titled.setTitle("两数之和（加强版）");
        assertTrue(service.reviewAfterEdit(question(APPROVED), titled, null, null, false, author));
        assertEquals(PENDING, titled.getReviewStatus());

        Question definitions = new Question();
        definitions.setJudgeCase("{\"inputDefinitions\":[{\"name\":\"n\",\"type\":\"INTEGER\"}]}");
        assertTrue(service.reviewAfterEdit(question(APPROVED), definitions, null, null, false, author));

        Question cases = new Question();
        assertTrue(service.reviewAfterEdit(question(APPROVED), cases, null, null, true, author));
        assertEquals(PENDING, cases.getReviewStatus());
    }

    @Test
    void changingOnlyTheStandardSolutionNeedsNoReview() {
        Question update = new Question();
        update.setStandardLanguage("python");
        update.setStandardCode("print(1)");

        assertFalse(service.reviewAfterEdit(question(APPROVED), update, null, null, false, author));
    }

    @Test
    void changedStarterCodeNeedsReviewTheSameCodeDoesNot() {
        when(starterCodeService.listByQuestionId(10L)).thenReturn(List.of(starterCode("java", "class Main {}")));
        List<QuestionStarterCodeSaveRequest> requests = List.of(new QuestionStarterCodeSaveRequest());

        when(starterCodeService.normalizeStarterCodes(requests, null))
                .thenReturn(List.of(starterCode("java", "class Main {}")));
        assertFalse(service.reviewAfterEdit(question(APPROVED), new Question(), requests, null, false, author));

        when(starterCodeService.normalizeStarterCodes(requests, null))
                .thenReturn(List.of(starterCode("java", "class Main { int x; }")));
        assertTrue(service.reviewAfterEdit(question(APPROVED), new Question(), requests, null, false, author));
    }

    @Test
    void editingARejectedQuestionSubmitsItAgainButAdminsChangeNothing() {
        Question update = new Question();
        update.setTags("[\"数组\"]");
        assertTrue(service.reviewAfterEdit(question(REJECTED), update, null, null, false, author));
        assertEquals(PENDING, update.getReviewStatus());

        Question byAdmin = new Question();
        byAdmin.setTitle("管理员改的标题");
        assertFalse(service.reviewAfterEdit(question(APPROVED), byAdmin, null, null, false, admin));
        assertNull(byAdmin.getReviewStatus());
    }

    // endregion

    // region 审核

    @Test
    void rejectingNeedsAShortReason() {
        doReturn(question(PENDING)).when(service).getById(10L);

        BusinessException missing = assertThrows(BusinessException.class,
                () -> service.review(reviewRequest(false, "  "), admin));
        assertEquals(ErrorCode.PARAMS_ERROR.getCode(), missing.getCode());
        assertThrows(BusinessException.class, () -> service.review(reviewRequest(false, "很".repeat(201)), admin));
        verify(service, never()).update(any(Wrapper.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void reviewingRecordsTheResultWithoutTouchingTheUpdateTime() {
        doReturn(question(PENDING)).when(service).getById(10L);
        doReturn(true).when(service).update(any(Wrapper.class));

        assertTrue(service.review(reviewRequest(false, " 用例太少 "), admin));

        ArgumentCaptor<Wrapper<Question>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(service).update(captor.capture());
        UpdateWrapper<Question> wrapper = (UpdateWrapper<Question>) captor.getValue();
        String sqlSet = wrapper.getSqlSet();
        assertTrue(sqlSet.contains("reviewStatus") && sqlSet.contains("reviewMessage")
                && sqlSet.contains("updateTime = updateTime"), sqlSet);
        assertTrue(wrapper.getParamNameValuePairs().containsValue(REJECTED));
        assertTrue(wrapper.getParamNameValuePairs().containsValue("用例太少"));
        assertTrue(wrapper.getParamNameValuePairs().containsValue(admin.getId()));
        // 下架、上架都改了题库：标签统计要重算
        verify(service).clearTagStats();
    }

    @Test
    void theAuthorIsToldTheResult() {
        doReturn(true).when(service).update(any(Wrapper.class));

        doReturn(question(PENDING)).when(service).getById(10L);
        service.review(reviewRequest(true, null), admin);
        doReturn(question(PENDING)).when(service).getById(10L);
        service.review(reviewRequest(false, " 用例太少 "), admin);
        // 通过以后又驳回是下架
        doReturn(question(APPROVED)).when(service).getById(10L);
        service.review(reviewRequest(false, "题面抄的"), admin);

        List<Notification> sent = sentNotifications();
        assertEquals(List.of("approved", "rejected", "removed"),
                sent.stream().map(Notification::getResult).toList());
        Notification rejected = sent.get(1);
        assertEquals(author.getId(), rejected.getUserId());
        assertEquals("review", rejected.getType());
        assertEquals(10L, rejected.getQuestionId());
        assertEquals("两数之和", rejected.getTitle());
        assertEquals("用例太少", rejected.getContent());
        assertNull(sent.getFirst().getContent());
    }

    @Test
    void noNotificationForMyOwnQuestionOrApprovingItAgain() {
        doReturn(true).when(service).update(any(Wrapper.class));

        Question own = question(PENDING);
        own.setUserId(admin.getId());
        doReturn(own).when(service).getById(10L);
        service.review(reviewRequest(true, null), admin);
        doReturn(question(APPROVED)).when(service).getById(10L);
        service.review(reviewRequest(true, null), admin);

        verify(notificationService, never()).send(any());
    }

    @Test
    void reviewingAMissingQuestionIsNotFound() {
        doReturn(null).when(service).getById(10L);
        assertNotFound(() -> service.review(reviewRequest(true, null), admin));
    }

    // endregion

    private static void assertNotFound(org.junit.jupiter.api.function.Executable executable) {
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(),
                assertThrows(BusinessException.class, executable).getCode());
    }

    private Question question(int status) {
        Question question = new Question();
        question.setId(10L);
        question.setUserId(author.getId());
        question.setTitle("两数之和");
        question.setContent("给定数组");
        question.setTags("[\"数组\"]");
        question.setJudgeCase("{\"inputDefinitions\":[]}");
        question.setReviewStatus(status);
        return question;
    }

    private static QuestionStarterCode starterCode(String language, String code) {
        QuestionStarterCode starterCode = new QuestionStarterCode();
        starterCode.setLanguage(language);
        starterCode.setStarterCode(code);
        return starterCode;
    }

    private List<Notification> sentNotifications() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Notification>> captor = ArgumentCaptor.forClass(List.class);
        verify(notificationService, org.mockito.Mockito.atLeastOnce()).send(captor.capture());
        return captor.getAllValues().stream().flatMap(List::stream).toList();
    }

    private static QuestionReviewRequest reviewRequest(boolean approved, String message) {
        QuestionReviewRequest request = new QuestionReviewRequest();
        request.setId(10L);
        request.setApproved(approved);
        request.setMessage(message);
        return request;
    }

    private static User user(long id) {
        User user = new User();
        user.setId(id);
        return user;
    }
}
