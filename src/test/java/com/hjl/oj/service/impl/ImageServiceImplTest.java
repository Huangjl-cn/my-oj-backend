package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.hjl.oj.chat.ChatImages;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.image.ImageProperties;
import com.hjl.oj.image.ImageStorage;
import com.hjl.oj.mapper.ImageCleanupRunMapper;
import com.hjl.oj.model.dto.setting.ImageLimits;
import com.hjl.oj.model.entity.Image;
import com.hjl.oj.model.entity.ImageCleanupRun;
import com.hjl.oj.model.entity.ImageRef;
import com.hjl.oj.model.entity.Note;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.entity.UserImageLimit;
import com.hjl.oj.model.vo.ImageCleanupRunVO;
import com.hjl.oj.model.vo.ImageUploadVO;
import com.hjl.oj.model.vo.ImageUsageVO;
import com.hjl.oj.model.vo.UserImageLimitVO;
import com.hjl.oj.service.ImageRefService;
import com.hjl.oj.service.NoteService;
import com.hjl.oj.service.QuestionFeedbackService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.UserImageLimitService;
import com.hjl.oj.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ImageServiceImplTest {

    private static final String NOTE_URL = "/img/check/note/2026/12/0123456789abcdef0123456789abcdef.webp";

    private static final String FEEDBACK_URL = "/img/check/feedback/2026/12/0123456789abcdef0123456789abcdef.png";

    private static final String AVATAR_URL = "/img/pub/avatar/2026/12/fedcba9876543210fedcba9876543210.webp";

    private static final String CHAT_URL = "/img/check/chat/2026/12/0123456789abcdef0123456789abcdef.webp";

    private final ImageStorage storage = mock(ImageStorage.class);

    private final UserImageLimitService limits = mock(UserImageLimitService.class);

    private final ImageRefService refs = mock(ImageRefService.class);

    private final NoteService noteService = mock(NoteService.class);

    private final QuestionService questionService = mock(QuestionService.class);

    private final UserService userService = mock(UserService.class);

    private final ImageCleanupRunMapper runMapper = mock(ImageCleanupRunMapper.class);

    private final QuestionFeedbackService feedbackService = mock(QuestionFeedbackService.class);

    private final ChatImages chatImages = mock(ChatImages.class);

    private final ImageProperties properties = new ImageProperties();

    private final User me = user(1L);

    private final User admin = user(9L);

    private ImageServiceImpl service;

    @BeforeEach
    void setUp() {
        service = spy(new ImageServiceImpl());
        ReflectionTestUtils.setField(service, "imageStorage", storage);
        ReflectionTestUtils.setField(service, "imageProperties", properties);
        ReflectionTestUtils.setField(service, "userImageLimitService", limits);
        ReflectionTestUtils.setField(service, "imageRefService", refs);
        ReflectionTestUtils.setField(service, "noteService", noteService);
        ReflectionTestUtils.setField(service, "questionService", questionService);
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "cleanupRunMapper", runMapper);
        ReflectionTestUtils.setField(service, "questionFeedbackService", feedbackService);
        ReflectionTestUtils.setField(service, "chatImages", chatImages);
        when(limits.getLimits(anyLong())).thenAnswer(call -> ImageLimits.defaults());
        when(userService.isAdmin(admin)).thenReturn(true);
        doReturn(true).when(service).save(any(Image.class));
        doReturn(0L).when(service).todayCount(anyLong());
        doReturn(0L).when(service).usedBytes(anyLong());
    }

    @Test
    void notesGetAPrivateAddressAndTheFileGoesToStorage() throws IOException {
        ArgumentCaptor<Image> saved = ArgumentCaptor.forClass(Image.class);

        ImageUploadVO vo = service.upload(png(1200, 800, 0), "note", me);

        assertTrue(vo.getUrl().matches("/img/check/note/\\d{4}/\\d{2}/[0-9a-f]{32}\\.png"), vo.getUrl());
        assertEquals(1200, vo.getWidth());
        assertEquals(800, vo.getHeight());
        verify(storage).put(eq(vo.getUrl().substring(5)), any(InputStream.class), eq((long) vo.getSize()),
                eq("image/png"));
        verify(service).save(saved.capture());
        assertEquals(1L, saved.getValue().getUserId());
        assertEquals("note", saved.getValue().getPurpose());
    }

    @Test
    void onlyAdminsQuestionImagesSkipTheCheck() {
        assertTrue(service.upload(png(10, 10, 0), "question", admin).getUrl().startsWith("/img/pub/question/"));
        assertTrue(service.upload(png(10, 10, 0), "question", me).getUrl().startsWith("/img/check/question/"));
    }

    @Test
    void refusesWhatIsNotAnImage() {
        MockMultipartFile svg = new MockMultipartFile("file", "a.png", "image/png",
                "<svg><script>alert(1)</script></svg>".getBytes());

        assertMessage(() -> service.upload(svg, "note", me), "只支持 PNG、JPEG、GIF、WebP 图片");
        assertMessage(() -> service.upload(png(10, 10, 0), "other", me), "不支持的图片用途");
        assertMessage(() -> service.upload(png(20_000, 10, 0), "note", admin), "图片尺寸过大");
        assertMessage(() -> service.upload(new MockMultipartFile("file", new byte[0]), "note", me), "请选择图片");
    }

    @Test
    void avatarsArePublicSmallAndStill() {
        assertTrue(service.upload(png(256, 256, 0), "avatar", me).getUrl()
                .matches("/img/pub/avatar/\\d{4}/\\d{2}/[0-9a-f]{32}\\.png"));

        // 管理员也一样：头像到处都显示
        assertMessage(() -> service.upload(png(2000, 2000, 0), "avatar", admin), "头像图片过大");
        assertMessage(() -> service.upload(png(256, 256, 600 * 1024), "avatar", admin), "头像图片过大");
        assertMessage(() -> service.upload(gif(64, 64), "avatar", admin), "头像不支持 GIF");
    }

    @Test
    void anAvatarIsAPresetOrAnImageTheUserUploaded() {
        Image mine = stored(40L, AVATAR_URL.substring(5), 9000);
        mine.setUserId(1L);
        doReturn(mine).when(service).getOne(any(Wrapper.class));

        assertNull(service.checkAvatar(null, 1L));
        assertEquals("", service.checkAvatar("  ", 1L));
        assertEquals("avatar_pixel_art_01", service.checkAvatar(" avatar_pixel_art_01 ", null));
        // 带域名、带 ? 的也认，存的时候去掉
        assertEquals(AVATAR_URL, service.checkAvatar("https://myoj.space" + AVATAR_URL + "?v=2", 1L));

        assertMessage(() -> service.checkAvatar(AVATAR_URL, 2L), "头像无效");
        assertMessage(() -> service.checkAvatar(AVATAR_URL, null), "头像无效");
        assertMessage(() -> service.checkAvatar(NOTE_URL, 1L), "头像无效");
        assertMessage(() -> service.checkAvatar("https://example.com/a.png", 1L), "头像无效");
        assertMessage(() -> service.checkAvatar("javascript:alert(1)", 1L), "头像无效");

        doReturn(null).when(service).getOne(any(Wrapper.class));
        assertMessage(() -> service.checkAvatar(AVATAR_URL, 1L), "头像无效");
    }

    @Test
    void usersHaveLimitsAndAdminsDoNot() {
        MockMultipartFile big = png(10, 10, 3 * 1024 * 1024);

        BusinessException tooBig = assertThrows(BusinessException.class, () -> service.upload(big, "note", me));
        assertEquals(ErrorCode.IMAGE_LIMIT_ERROR.getCode(), tooBig.getCode());
        assertEquals("图片超过 2MB", tooBig.getMessage());

        doReturn(50L).when(service).todayCount(1L);
        assertMessage(() -> service.upload(png(10, 10, 0), "note", me), "今日上传已达 50 张");

        doReturn(0L).when(service).todayCount(1L);
        doReturn(200L * 1024 * 1024).when(service).usedBytes(1L);
        assertMessage(() -> service.upload(png(10, 10, 0), "note", me), "图片空间已满（200MB）");

        doReturn(999L).when(service).todayCount(9L);
        doReturn(Long.MAX_VALUE / 2).when(service).usedBytes(9L);
        assertTrue(service.upload(big, "note", admin).getUrl().startsWith("/img/check/note/"));
    }

    @Test
    void zeroInTheLimitsTurnsUploadsOff() {
        ImageLimits off = ImageLimits.defaults();
        off.setDailyCount(0);
        when(limits.getLimits(1L)).thenReturn(off);

        assertMessage(() -> service.upload(png(10, 10, 0), "note", me), "图片上传已关闭");
    }

    @Test
    void aPersonalLimitAppliesToThatUserOnly() {
        ImageLimits mine = ImageLimits.defaults();
        mine.setMaxBytes(100L * 1024);
        mine.setDailyCount(5);
        when(limits.getLimits(1L)).thenReturn(mine);
        MockMultipartFile picture = png(10, 10, 200 * 1024);

        assertMessage(() -> service.upload(picture, "note", me), "图片超过 100KB");
        ImageUsageVO usage = service.getUsage(me);
        assertEquals(5, usage.getDailyCount());
        assertEquals(100L * 1024, usage.getMaxBytes());
        assertTrue(service.upload(picture, "note", user(2L)).getUrl().startsWith("/img/check/note/"));
    }

    @Test
    void aFailedWriteIsReportedAndNothingIsRecorded() throws IOException {
        doThrow(new IOException("OSS 连不上")).when(storage).put(anyString(), any(), anyLong(), anyString());

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.upload(png(10, 10, 0), "note", me));

        assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), error.getCode());
        verify(service, never()).save(any(Image.class));
    }

    @Test
    void aFileThatCouldNotBeRecordedIsRemovedAgain() throws IOException {
        doReturn(false).when(service).save(any(Image.class));

        assertThrows(BusinessException.class, () -> service.upload(png(10, 10, 0), "note", me));

        verify(storage).delete(anyString());
    }

    @Test
    void usageShowsLimitsOnlyForUsers() {
        doReturn(3L).when(service).todayCount(1L);
        doReturn(1024L).when(service).usedBytes(1L);

        ImageUsageVO mine = service.getUsage(me);
        ImageUsageVO admins = service.getUsage(admin);

        assertFalse(mine.getUnlimited());
        assertEquals(3L, mine.getTodayCount());
        assertEquals(1024L, mine.getUsedBytes());
        assertEquals(50, mine.getDailyCount());
        assertEquals(200L * 1024 * 1024, mine.getQuotaBytes());
        assertTrue(admins.getUnlimited());
        assertNull(admins.getQuotaBytes());
        assertEquals(properties.getHardMaxBytes(), admins.getMaxBytes());
    }

    @Test
    void publicImagesAreForEveryoneAndUnknownOnesForNoOne() {
        assertTrue(service.canView("/img/pub/question/2026/12/0123456789abcdef0123456789abcdef.png", null));
        assertFalse(service.canView("/img/check/note/2026/12/nope.png", me));
        assertFalse(service.canView(null, me));

        doReturn(null).when(service).getOne(any(Wrapper.class));
        assertFalse(service.canView(NOTE_URL, me));
    }

    @Test
    void noteImagesFollowTheNote() {
        doReturn(image(1L)).when(service).getOne(any(Wrapper.class));
        User stranger = user(2L);
        Note note = new Note();
        note.setId(7L);
        note.setUserId(1L);
        when(refs.list(any(Wrapper.class))).thenReturn(List.of(ref("note", 7L)));
        when(noteService.getForVisibility(7L)).thenReturn(note);

        // 上传的人总能看
        assertTrue(service.canView(NOTE_URL, me));

        when(noteService.isVisibleTo(note, stranger)).thenReturn(false);
        assertFalse(service.canView(NOTE_URL, stranger));
        assertFalse(service.canView(NOTE_URL, null));

        // 笔记分享给了他（而且还是好友）
        when(noteService.isVisibleTo(note, stranger)).thenReturn(true);
        assertTrue(service.canView(NOTE_URL, stranger));
    }

    @Test
    void copyingSomeoneElsesImageIntoYourNoteDoesNotOpenItUp() {
        doReturn(image(1L)).when(service).getOne(any(Wrapper.class));
        User stranger = user(2L);
        Note strangersNote = new Note();
        strangersNote.setId(8L);
        strangersNote.setUserId(2L);
        when(refs.list(any(Wrapper.class))).thenReturn(List.of(ref("note", 8L)));
        when(noteService.getForVisibility(8L)).thenReturn(strangersNote);
        when(noteService.isVisibleTo(strangersNote, stranger)).thenReturn(true);

        assertFalse(service.canView(NOTE_URL, stranger));
    }

    @Test
    void questionImagesFollowTheReview() {
        doReturn(image(1L)).when(service).getOne(any(Wrapper.class));
        Question question = new Question();
        question.setId(5L);
        question.setUserId(1L);
        when(refs.list(any(Wrapper.class))).thenReturn(List.of(ref("question", 5L)));
        when(questionService.getForVisibility(5L)).thenReturn(question);

        when(questionService.isVisibleTo(question, null)).thenReturn(false);
        assertFalse(service.canView(NOTE_URL, null));

        // 审核通过后，没登录的人也能看
        when(questionService.isVisibleTo(question, null)).thenReturn(true);
        assertTrue(service.canView(NOTE_URL, null));
    }

    @Test
    void feedbackScreenshotsAreForTheirOwnerAndAdmins() {
        doReturn(image(1L)).when(service).getOne(any(Wrapper.class));
        User stranger = user(2L);
        when(refs.list(any(Wrapper.class))).thenReturn(List.of(ref("feedback", 40L)));
        when(feedbackService.isOwnedBy(40L, 1L)).thenReturn(true);

        assertTrue(service.canView(FEEDBACK_URL, me));
        assertTrue(service.canView(FEEDBACK_URL, admin));
        assertFalse(service.canView(FEEDBACK_URL, stranger));
        assertFalse(service.canView(FEEDBACK_URL, null));

        // 地址被抄进了别人的反馈：管理员也不靠那条反馈看
        when(feedbackService.isOwnedBy(40L, 1L)).thenReturn(false);
        assertFalse(service.canView(FEEDBACK_URL, admin));
    }

    @Test
    void chatImagesTakeNoSpaceButCountForTheDay() {
        doReturn(200L * 1024 * 1024).when(service).usedBytes(1L);
        assertTrue(service.upload(png(10, 10, 0), "chat", me).getUrl().startsWith("/img/check/chat/"));

        assertMessage(() -> service.upload(png(10, 10, 3 * 1024 * 1024), "chat", me), "图片超过 2MB");
        doReturn(50L).when(service).todayCount(1L);
        assertMessage(() -> service.upload(png(10, 10, 0), "chat", me), "今日上传已达 50 张");
    }

    @Test
    void chatImagesAreLeftOutOfTheSpace() {
        doCallRealMethod().when(service).usedBytes(5L);
        ArgumentCaptor<Wrapper> query = ArgumentCaptor.forClass(Wrapper.class);
        doReturn(List.of(1234L)).when(service).listObjs(query.capture());

        assertEquals(1234L, service.usedBytes(5L));

        AbstractWrapper<?, ?, ?> wrapper = (AbstractWrapper<?, ?, ?>) query.getValue();
        assertTrue(wrapper.getSqlSegment().contains("purpose <>"), wrapper.getSqlSegment());
        assertTrue(wrapper.getParamNameValuePairs().containsValue("chat"));
    }

    @Test
    void chatImagesFollowTheConversation() {
        Image image = image(1L);
        image.setObjectKey(CHAT_URL.substring(5));
        doReturn(image).when(service).getOne(any(Wrapper.class));
        when(refs.list(any(Wrapper.class))).thenReturn(List.of(ref("chat", 77L)));
        User peer = user(2L);
        when(chatImages.isVisibleTo(77L, 1L, peer, false)).thenReturn(true);
        when(chatImages.isVisibleTo(77L, 1L, admin, true)).thenReturn(true);

        assertTrue(service.canView(CHAT_URL, me));
        assertTrue(service.canView(CHAT_URL, peer));
        assertTrue(service.canView(CHAT_URL, admin));
        assertFalse(service.canView(CHAT_URL, user(3L)));
        assertFalse(service.canView(CHAT_URL, null));
    }

    @Test
    void cleanupFirstLetsExpiredChatImagesGo() {
        doReturn(List.of()).when(service).list(any(Wrapper.class));

        service.cleanup(ImageCleanupRun.SCHEDULE, null);

        InOrder order = inOrder(chatImages, service);
        order.verify(chatImages).expireRefs();
        order.verify(service).list(any(Wrapper.class));
    }

    @Test
    void aBrokenChatExpiryDoesNotStopTheCleanup() {
        when(chatImages.expireRefs()).thenThrow(new IllegalStateException("数据库忙"));
        doReturn(List.of()).when(service).list(any(Wrapper.class));

        assertEquals(ImageCleanupRun.DONE, service.cleanup(ImageCleanupRun.SCHEDULE, null).getStatus());
    }

    @Test
    void adminsDeleteRightAway() throws IOException {
        Image image = image(1L);
        image.setId(30L);
        doReturn(image).when(service).getOne(any(Wrapper.class));
        doReturn(true).when(service).removeById(30L);

        assertTrue(service.deleteByAdmin("https://myoj.space" + NOTE_URL));

        verify(storage).delete(NOTE_URL.substring(5));
        verify(service).removeById(30L);
        verify(refs).remove(any(Wrapper.class));
        verify(userService, never()).update(any(Wrapper.class));
        assertMessage(() -> service.deleteByAdmin("https://example.com/a.png"), "不是本站的图片地址");
    }

    @Test
    void deletingAnAvatarPutsItsUserBackOnTheDefault() throws IOException {
        Image avatar = stored(41L, AVATAR_URL.substring(5), 9000);
        avatar.setUserId(1L);
        doReturn(avatar).when(service).getOne(any(Wrapper.class));
        doReturn(true).when(service).removeById(41L);

        assertTrue(service.deleteByAdmin(AVATAR_URL));

        verify(storage).delete(AVATAR_URL.substring(5));
        verify(userService).update(any(Wrapper.class));
    }

    @Test
    void cleanupDeletesUnusedImagesRecordsTheRunAndKeepsGoingAfterAFailure() throws IOException {
        properties.getCleanup().setBatchSize(2);
        Image a = stored(1L, "check/note/2026/01/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.png", 1000);
        Image b = stored(2L, "check/note/2026/01/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb.png", 2000);
        Image c = stored(3L, "check/note/2026/01/cccccccccccccccccccccccccccccccc.png", 4000);
        doReturn(List.of(a, b, c)).when(service).list(any(Wrapper.class));
        doReturn(true).when(service).removeById(anyLong());
        doThrow(new IOException("OSS 超时")).when(storage).delete(b.getObjectKey());
        ArgumentCaptor<ImageCleanupRun> updated = ArgumentCaptor.forClass(ImageCleanupRun.class);

        ImageCleanupRun run = service.cleanup(ImageCleanupRun.MANUAL, 9L);

        verify(storage).delete(a.getObjectKey());
        verify(storage, never()).delete(c.getObjectKey());
        verify(service, times(1)).removeById(anyLong());
        verify(runMapper).insert(any(ImageCleanupRun.class));
        verify(runMapper).updateById(updated.capture());
        assertEquals(ImageCleanupRun.DONE, run.getStatus());
        assertEquals(1, run.getDeletedCount());
        assertEquals(1000L, run.getFreedBytes());
        assertEquals(1, run.getFailedCount());
        assertEquals(1, run.getMoreLeft());
        assertEquals("manual", run.getTriggerType());
        assertEquals(9L, run.getOperatorId());
        assertEquals("1 张未删：OSS 超时", run.getMessage());
        assertEquals(run, updated.getValue());
    }

    @Test
    void aCleanupThatBreaksIsRecordedAsFailed() {
        doThrow(new IllegalStateException("数据库连不上")).when(service).list(any(Wrapper.class));

        ImageCleanupRun run = service.cleanup(ImageCleanupRun.SCHEDULE, null);

        assertEquals(ImageCleanupRun.FAILED, run.getStatus());
        assertEquals("数据库连不上", run.getMessage());
        verify(runMapper).updateById(run);
    }

    @Test
    void runsLeftRunningByARestartShowAsInterrupted() {
        ImageCleanupRun live = run(ImageCleanupRun.RUNNING, ImageCleanupRun.MANUAL, 9L);
        ImageCleanupRun old = run(ImageCleanupRun.RUNNING, ImageCleanupRun.SCHEDULE, null);
        ImageCleanupRun done = run(ImageCleanupRun.DONE, ImageCleanupRun.SCHEDULE, null);
        when(runMapper.selectList(any(Wrapper.class))).thenReturn(List.of(live, old, done));
        User operator = user(9L);
        operator.setUserName("管理员小王");
        doReturn(List.of(operator)).when(userService).listByIds(any());

        List<ImageCleanupRunVO> whileRunning = service.listCleanupRuns(true);
        List<ImageCleanupRunVO> afterRestart = service.listCleanupRuns(false);

        assertEquals(List.of("running", "interrupted", "done"),
                whileRunning.stream().map(ImageCleanupRunVO::getStatus).toList());
        assertEquals("管理员小王", whileRunning.get(0).getOperatorName());
        assertNull(whileRunning.get(1).getOperatorName());
        assertEquals("interrupted", afterRestart.get(0).getStatus());
    }

    @Test
    void listsPersonalLimitsWithTheirUsersAndUsage() {
        UserImageLimit mine = new UserImageLimit();
        mine.setUserId(1L);
        mine.setDailyCount(5);
        UserImageLimit deletedUsers = new UserImageLimit();
        deletedUsers.setUserId(7L);
        deletedUsers.setQuotaBytes(0L);
        when(limits.list(any(Wrapper.class))).thenReturn(List.of(mine, deletedUsers));
        me.setUserName("小明");
        me.setUserAccount("xiaoming");
        doReturn(List.of(me)).when(userService).listByIds(any());
        doReturn(4096L).when(service).usedBytes(1L);

        List<UserImageLimitVO> list = service.listUserLimits();

        assertEquals(1, list.size());
        UserImageLimitVO vo = list.get(0);
        assertEquals(1L, vo.getUserId());
        assertEquals("小明", vo.getUserName());
        assertEquals("xiaoming", vo.getUserAccount());
        assertEquals(5, vo.getDailyCount());
        assertNull(vo.getMaxBytes());
        assertEquals(4096L, vo.getUsedBytes());
    }

    @Test
    void noPersonalLimitsNeedNoUserLookup() {
        when(limits.list(any(Wrapper.class))).thenReturn(List.of());

        assertTrue(service.listUserLimits().isEmpty());
        verify(userService, never()).listByIds(any());
    }

    private static void assertMessage(Runnable action, String message) {
        BusinessException error = assertThrows(BusinessException.class, action::run);
        assertEquals(message, error.getMessage());
    }

    /**
     * 一张宽高为 width×height 的 PNG（只有文件头），再补 padding 个字节把文件撑大
     */
    private static MockMultipartFile png(int width, int height, int padding) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 13,
                'I', 'H', 'D', 'R'});
        out.writeBytes(new byte[]{(byte) (width >>> 24), (byte) (width >> 16), (byte) (width >> 8), (byte) width});
        out.writeBytes(new byte[]{(byte) (height >>> 24), (byte) (height >> 16), (byte) (height >> 8),
                (byte) height});
        out.writeBytes(new byte[padding]);
        return new MockMultipartFile("file", "shot.png", "image/png", out.toByteArray());
    }

    /**
     * 一张宽高为 width×height 的 GIF（只有文件头）
     */
    private static MockMultipartFile gif(int width, int height) {
        byte[] head = {'G', 'I', 'F', '8', '9', 'a', (byte) width, (byte) (width >> 8), (byte) height,
                (byte) (height >> 8), 0, 0, 0, 0};
        return new MockMultipartFile("file", "a.gif", "image/gif", head);
    }

    private static User user(long id) {
        User user = new User();
        user.setId(id);
        return user;
    }

    private static Image image(long ownerId) {
        Image image = new Image();
        image.setId(20L);
        image.setUserId(ownerId);
        image.setObjectKey(NOTE_URL.substring(5));
        image.setContentType("image/webp");
        return image;
    }

    private static Image stored(long id, String key, int size) {
        Image image = new Image();
        image.setId(id);
        image.setObjectKey(key);
        image.setSize(size);
        return image;
    }

    private static ImageRef ref(String type, long refId) {
        ImageRef ref = new ImageRef();
        ref.setImageId(20L);
        ref.setRefType(type);
        ref.setRefId(refId);
        return ref;
    }

    private static ImageCleanupRun run(String status, String trigger, Long operatorId) {
        ImageCleanupRun run = new ImageCleanupRun();
        run.setStatus(status);
        run.setTriggerType(trigger);
        run.setOperatorId(operatorId);
        run.setDeletedCount(0);
        run.setFreedBytes(0L);
        run.setFailedCount(0);
        run.setMoreLeft(0);
        run.setStartTime(new Date());
        return run;
    }
}
