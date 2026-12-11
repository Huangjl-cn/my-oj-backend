package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.mapper.ImageMapper;
import com.hjl.oj.mapper.QuestionFeedbackMapper;
import com.hjl.oj.model.dto.feedback.QuestionFeedbackAddRequest;
import com.hjl.oj.model.dto.feedback.QuestionFeedbackHandleRequest;
import com.hjl.oj.model.entity.Image;
import com.hjl.oj.model.entity.Notification;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionFeedback;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ImagePurposeEnum;
import com.hjl.oj.model.vo.QuestionFeedbackVO;
import com.hjl.oj.service.ImageRefService;
import com.hjl.oj.service.NotificationService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuestionFeedbackServiceImplTest {

    private static final long ME = 1L;

    private static final long QUESTION = 5L;

    private static final String SHOT = "check/feedback/2026/12/0123456789abcdef0123456789abcdef.png";

    private static final String OTHER_SHOT = "check/feedback/2026/12/fedcba9876543210fedcba9876543210.png";

    private final QuestionFeedbackMapper feedbackMapper = mock(QuestionFeedbackMapper.class);

    private final ImageMapper imageMapper = mock(ImageMapper.class);

    private final ImageRefService imageRefService = mock(ImageRefService.class);

    private final QuestionService questionService = mock(QuestionService.class);

    private final UserService userService = mock(UserService.class);

    private final NotificationService notificationService = mock(NotificationService.class);

    private final User me = user(ME);

    private final User admin = user(9L);

    private QuestionFeedbackServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new QuestionFeedbackServiceImpl();
        ReflectionTestUtils.setField(service, "feedbackMapper", feedbackMapper);
        ReflectionTestUtils.setField(service, "imageMapper", imageMapper);
        ReflectionTestUtils.setField(service, "imageRefService", imageRefService);
        ReflectionTestUtils.setField(service, "questionService", questionService);
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        Question question = new Question();
        question.setId(QUESTION);
        question.setTitle("两数之和");
        when(questionService.getVisibleQuestion(QUESTION, me)).thenReturn(question);
        when(questionService.getById(QUESTION)).thenReturn(question);
        when(feedbackMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        when(feedbackMapper.insert(any(QuestionFeedback.class))).thenAnswer(call -> {
            call.<QuestionFeedback>getArgument(0).setId(40L);
            return 1;
        });
    }

    // region 反馈

    @Test
    void savesTheFeedbackWithMyScreenshots() {
        when(imageMapper.selectList(any(Wrapper.class))).thenReturn(List.of(image(SHOT, ME)));

        long id = service.add(request("case", " 用例 3 的答案不对 ",
                List.of("https://myoj.space/img/" + SHOT + "?v=1"), "java"), me);

        assertEquals(40L, id);
        ArgumentCaptor<QuestionFeedback> saved = ArgumentCaptor.forClass(QuestionFeedback.class);
        verify(feedbackMapper).insert(saved.capture());
        assertEquals(QUESTION, saved.getValue().getQuestionId());
        assertEquals(ME, saved.getValue().getUserId());
        assertEquals("case", saved.getValue().getType());
        assertEquals("用例 3 的答案不对", saved.getValue().getContent());
        assertEquals("[\"/img/" + SHOT + "\"]", saved.getValue().getImages());
        assertEquals("java", saved.getValue().getLanguage());
        assertEquals(0, saved.getValue().getStatus());
        verify(imageRefService).syncRefs(ImagePurposeEnum.FEEDBACK, 40L, "/img/" + SHOT);
    }

    @Test
    void screenshotsAreOptional() {
        service.add(request("statement", "示例 2 的输出写错了", null, null), me);

        ArgumentCaptor<QuestionFeedback> saved = ArgumentCaptor.forClass(QuestionFeedback.class);
        verify(feedbackMapper).insert(saved.capture());
        assertNull(saved.getValue().getImages());
        verify(imageMapper, never()).selectList(any(Wrapper.class));
    }

    @Test
    void checksWhatIsSent() {
        assertMessage(() -> service.add(request("typo", "x", null, null), me), "选一个类型");
        assertMessage(() -> service.add(request("case", "  ", null, null), me), "说说哪里有问题");
        assertMessage(() -> service.add(request("case", "字".repeat(501), null, null), me), "最多 500 字");
        List<String> four = List.of(SHOT, OTHER_SHOT,
                "check/feedback/2026/12/00000000000000000000000000000000.png",
                "check/feedback/2026/12/11111111111111111111111111111111.png").stream()
                .map(key -> "/img/" + key).toList();
        assertMessage(() -> service.add(request("case", "看图", four, null), me), "最多 3 张截图");
        verify(feedbackMapper, never()).insert(any(QuestionFeedback.class));
    }

    @Test
    void onlyMyOwnFeedbackScreenshotsCount() {
        // 笔记图、外站图不行
        assertMessage(() -> service.add(request("case", "看图",
                List.of("/img/check/note/2026/12/0123456789abcdef0123456789abcdef.png"), null), me), "截图无效");
        assertMessage(() -> service.add(request("case", "看图",
                List.of("https://example.com/a.png"), null), me), "截图无效");
        // 别人传的反馈截图也不行
        when(imageMapper.selectList(any(Wrapper.class))).thenReturn(List.of(image(SHOT, ME), image(OTHER_SHOT, 2L)));
        assertMessage(() -> service.add(request("case", "看图",
                List.of("/img/" + SHOT, "/img/" + OTHER_SHOT), null), me), "截图无效");
        verify(feedbackMapper, never()).insert(any(QuestionFeedback.class));
    }

    @Test
    void aQuestionIHaveNoAccessToIsNotFound() {
        when(questionService.getVisibleQuestion(6L, me)).thenThrow(new BusinessException(ErrorCode.NOT_FOUND_ERROR));
        QuestionFeedbackAddRequest request = request("case", "x", null, null);
        request.setQuestionId(6L);

        BusinessException error = assertThrows(BusinessException.class, () -> service.add(request, me));
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), error.getCode());
        verify(feedbackMapper, never()).insert(any(QuestionFeedback.class));
    }

    @Test
    void tenADay() {
        when(feedbackMapper.selectCount(any(Wrapper.class))).thenReturn(10L);

        assertMessage(() -> service.add(request("case", "x", null, null), me), "今天反馈太多了，明天再来");
        verify(feedbackMapper, never()).insert(any(QuestionFeedback.class));
    }

    @Test
    void listsMyFeedbackWithTheReply() {
        QuestionFeedback row = feedback(40L, 1);
        row.setImages("[\"/img/" + SHOT + "\"]");
        row.setReply("已经改好了，谢谢");
        when(feedbackMapper.selectList(any(Wrapper.class))).thenReturn(List.of(row));

        List<QuestionFeedbackVO> mine = service.listMine(QUESTION, me);

        assertEquals(1, mine.size());
        assertEquals("用例", mine.getFirst().getTypeText());
        assertEquals(List.of("/img/" + SHOT), mine.getFirst().getImages());
        assertEquals("已经改好了，谢谢", mine.getFirst().getReply());
        assertNull(mine.getFirst().getUser());
    }

    // endregion

    // region 处理

    @Test
    void handlingOnlyChangesPendingFeedback() {
        when(feedbackMapper.selectById(40L)).thenReturn(feedback(40L, 0));
        when(feedbackMapper.update(isNull(), any(Wrapper.class))).thenReturn(1);

        assertTrue(service.handle(handle(40L, 1, " 改好了 ", false), admin));

        ArgumentCaptor<UpdateWrapper<QuestionFeedback>> update = updateCaptor();
        verify(feedbackMapper).update(isNull(), update.capture());
        String sql = update.getValue().getSqlSegment();
        assertTrue(sql.contains("status") && sql.contains("id"), sql);
        assertFalse(sql.contains("questionId"), sql);
        assertTrue(update.getValue().getSqlSet().contains("reply"), update.getValue().getSqlSet());
        // 反馈的人收到结果和回复
        Notification sent = sentNotifications().getFirst();
        assertEquals(ME, sent.getUserId());
        assertEquals("feedback", sent.getType());
        assertEquals("fixed", sent.getResult());
        assertEquals(40L, sent.getRefId());
        assertEquals(QUESTION, sent.getQuestionId());
        assertEquals("case", sent.getSubType());
        assertEquals("两数之和", sent.getTitle());
        assertEquals("改好了", sent.getContent());

        // 已经被别人处理了
        when(feedbackMapper.update(isNull(), any(Wrapper.class))).thenReturn(0);
        assertMessage(() -> service.handle(handle(40L, 2, null, false), admin), "这条反馈已经处理过了");
    }

    @Test
    void handlingCanCloseTheWholeQuestion() {
        when(feedbackMapper.selectById(40L)).thenReturn(feedback(40L, 0));
        QuestionFeedback mineAgain = feedback(42L, 0);
        QuestionFeedback someoneElses = feedback(43L, 0);
        someoneElses.setUserId(2L);
        QuestionFeedback takenMeanwhile = feedback(44L, 0);
        takenMeanwhile.setUserId(3L);
        when(feedbackMapper.selectList(any(Wrapper.class))).thenReturn(List.of(mineAgain, someoneElses,
                takenMeanwhile));
        // 这一条、另外三条（最后一条被别的管理员先处理了）
        when(feedbackMapper.update(isNull(), any(Wrapper.class))).thenReturn(1, 1, 1, 0);

        assertTrue(service.handle(handle(40L, 2, "题面没问题", true), admin));

        ArgumentCaptor<UpdateWrapper<QuestionFeedback>> update = updateCaptor();
        verify(feedbackMapper, org.mockito.Mockito.times(4)).update(isNull(), update.capture());
        for (UpdateWrapper<QuestionFeedback> each : update.getAllValues()) {
            assertTrue(each.getSqlSegment().contains("status"), each.getSqlSegment());
        }
        // 每个反馈的人一条：我两条只发一条，没结掉的那条不发
        List<Notification> sent = sentNotifications();
        assertEquals(List.of(ME, 2L), sent.stream().map(Notification::getUserId).toList());
        assertTrue(sent.stream().allMatch(n -> "declined".equals(n.getResult())
                && "题面没问题".equals(n.getContent())));

        // 这一条已经处理过了，就不拿它去结别的
        when(feedbackMapper.selectById(41L)).thenReturn(feedback(41L, 1));
        assertMessage(() -> service.handle(handle(41L, 1, null, true), admin), "这条反馈已经处理过了");
    }

    @Test
    void handlingChecksTheRequest() {
        assertMessage(() -> service.handle(handle(40L, 0, null, false), admin), "选一种处理结果");
        assertMessage(() -> service.handle(handle(40L, 7, null, false), admin), "选一种处理结果");
        assertMessage(() -> service.handle(handle(40L, 1, "字".repeat(201), false), admin), "回复最多 200 字");
        when(feedbackMapper.selectById(anyLong())).thenReturn(null);
        assertMessage(() -> service.handle(handle(40L, 1, null, false), admin), "反馈不存在");
        verify(feedbackMapper, never()).update(any(), any(Wrapper.class));
    }

    @Test
    void anAdminsOwnFeedbackSendsNoNotification() {
        QuestionFeedback own = feedback(40L, 0);
        own.setUserId(admin.getId());
        when(feedbackMapper.selectById(40L)).thenReturn(own);
        when(feedbackMapper.update(isNull(), any(Wrapper.class))).thenReturn(1);

        assertTrue(service.handle(handle(40L, 1, null, false), admin));

        assertTrue(sentNotifications().isEmpty());
    }

    @Test
    void ownershipIsByTheFeedbackAuthor() {
        // 只问有没有「这条、这个人的」反馈，不读整行
        when(feedbackMapper.exists(any(Wrapper.class))).thenAnswer(call -> {
            Map<String, Object> eqs = WrapperConditions.eqs(call.getArgument(0));
            return Long.valueOf(40L).equals(eqs.get("id")) && Long.valueOf(ME).equals(eqs.get("userId"));
        });

        assertTrue(service.isOwnedBy(40L, ME));
        assertFalse(service.isOwnedBy(40L, 2L));
        assertFalse(service.isOwnedBy(41L, ME));
    }

    // endregion

    private List<Notification> sentNotifications() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Notification>> captor = ArgumentCaptor.forClass(List.class);
        verify(notificationService, org.mockito.Mockito.atLeastOnce()).send(captor.capture());
        return captor.getAllValues().stream().flatMap(List::stream).toList();
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<UpdateWrapper<QuestionFeedback>> updateCaptor() {
        return ArgumentCaptor.forClass(UpdateWrapper.class);
    }

    private static QuestionFeedbackAddRequest request(String type, String content, List<String> images,
                                                      String language) {
        QuestionFeedbackAddRequest request = new QuestionFeedbackAddRequest();
        request.setQuestionId(QUESTION);
        request.setType(type);
        request.setContent(content);
        request.setImages(images);
        request.setLanguage(language);
        return request;
    }

    private static QuestionFeedbackHandleRequest handle(long id, int status, String reply, boolean sameQuestion) {
        QuestionFeedbackHandleRequest request = new QuestionFeedbackHandleRequest();
        request.setId(id);
        request.setStatus(status);
        request.setReply(reply);
        request.setIncludeSameQuestion(sameQuestion);
        return request;
    }

    private static QuestionFeedback feedback(long id, int status) {
        QuestionFeedback feedback = new QuestionFeedback();
        feedback.setId(id);
        feedback.setQuestionId(QUESTION);
        feedback.setUserId(ME);
        feedback.setType("case");
        feedback.setContent("用例 3 的答案不对");
        feedback.setStatus(status);
        feedback.setCreateTime(new Date());
        return feedback;
    }

    private static Image image(String key, long userId) {
        Image image = new Image();
        image.setObjectKey(key);
        image.setUserId(userId);
        return image;
    }

    private static User user(long id) {
        User user = new User();
        user.setId(id);
        return user;
    }

    private static void assertMessage(Executable executable, String message) {
        assertEquals(message, assertThrows(BusinessException.class, executable).getMessage());
    }
}
