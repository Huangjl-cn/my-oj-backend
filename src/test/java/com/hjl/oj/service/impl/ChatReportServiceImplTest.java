package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.hjl.oj.chat.ChatProperties;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.mapper.ChatMemberMapper;
import com.hjl.oj.mapper.ChatMessageMapper;
import com.hjl.oj.mapper.ChatReportMapper;
import com.hjl.oj.model.dto.report.ChatReportHandleRequest;
import com.hjl.oj.model.dto.report.ChatReportRequest;
import com.hjl.oj.model.entity.ChatMember;
import com.hjl.oj.model.entity.ChatMessage;
import com.hjl.oj.model.entity.ChatReport;
import com.hjl.oj.model.entity.Notification;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ImagePurposeEnum;
import com.hjl.oj.model.vo.ChatReportVO;
import com.hjl.oj.service.ChatService;
import com.hjl.oj.service.FriendService;
import com.hjl.oj.service.ImageRefService;
import com.hjl.oj.service.NotificationService;
import com.hjl.oj.service.RelationService;
import com.hjl.oj.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatReportServiceImplTest {

    private static final long ME = 1L;

    private static final long BAD = 2L;

    private static final long ADMIN = 9L;

    private static final long CONVERSATION = 10L;

    private final ChatReportMapper reportMapper = mock(ChatReportMapper.class);

    private final ChatMessageMapper messageMapper = mock(ChatMessageMapper.class);

    private final ChatMemberMapper memberMapper = mock(ChatMemberMapper.class);

    private final UserService userService = mock(UserService.class);

    private final ChatService chatService = mock(ChatService.class);

    private final FriendService friendService = mock(FriendService.class);

    private final RelationService relationService = mock(RelationService.class);

    private final ImageRefService imageRefService = mock(ImageRefService.class);

    private final NotificationService notificationService = mock(NotificationService.class);

    private final ChatProperties properties = new ChatProperties();

    private final User me = user(ME, "user");

    private final User bad = user(BAD, "user");

    private final User admin = user(ADMIN, "admin");

    private ChatReportServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ChatReportServiceImpl();
        ReflectionTestUtils.setField(service, "reportMapper", reportMapper);
        ReflectionTestUtils.setField(service, "messageMapper", messageMapper);
        ReflectionTestUtils.setField(service, "memberMapper", memberMapper);
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "chatService", chatService);
        ReflectionTestUtils.setField(service, "friendService", friendService);
        ReflectionTestUtils.setField(service, "relationService", relationService);
        ReflectionTestUtils.setField(service, "imageRefService", imageRefService);
        ReflectionTestUtils.setField(service, "chatProperties", properties);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        when(userService.getById(ME)).thenReturn(me);
        when(userService.getById(BAD)).thenReturn(bad);
        when(userService.getById(ADMIN)).thenReturn(admin);
        when(memberMapper.selectOne(any())).thenReturn(new ChatMember());
        when(reportMapper.selectCount(any())).thenReturn(0L);
        when(messageMapper.selectById(400L)).thenReturn(message(400L, BAD, "加我领资料"));
        when(reportMapper.update(any(), any())).thenReturn(1);
    }

    // region 举报

    @Test
    void reportingAMessageKeepsWhatItSaid() {
        assertTrue(service.report(messageReport("ad"), me));

        ChatReport saved = savedReport();
        assertEquals("message", saved.getTargetType());
        assertEquals(BAD, saved.getTargetUserId());
        assertEquals(CONVERSATION, saved.getConversationId());
        assertEquals(0, saved.getStatus());
        assertTrue(saved.getSnapshot().contains("加我领资料"));
        verify(friendService, never()).block(anyLong(), any());
    }

    @Test
    void reportAndBlockTogether() {
        ChatReportRequest request = messageReport("harass");
        request.setBlock(true);

        service.report(request, me);

        verify(friendService).block(BAD, me);
    }

    @Test
    void onlyOthersMessagesThatAreStillThereCanBeReported() {
        when(messageMapper.selectById(401L)).thenReturn(message(401L, ME, "我自己的"));
        ChatMessage recalled = message(402L, BAD, "");
        recalled.setRecalled(1);
        when(messageMapper.selectById(402L)).thenReturn(recalled);

        assertEquals("这条消息不能举报",
                assertThrows(BusinessException.class, () -> service.report(messageReport(401L), me)).getMessage());
        assertEquals("消息已经撤回了",
                assertThrows(BusinessException.class, () -> service.report(messageReport(402L), me)).getMessage());
    }

    @Test
    void outsidersCannotReportAChat() {
        when(memberMapper.selectOne(any())).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.report(messageReport("ad"), me));
        verify(reportMapper, never()).insert(any(ChatReport.class));
    }

    @Test
    void aMessageIsReportedOncePerPerson() {
        when(reportMapper.insert(any(ChatReport.class))).thenThrow(new DuplicateKeyException("dup"));

        BusinessException error = assertThrows(BusinessException.class, () -> service.report(messageReport("ad"), me));

        assertEquals("你已经举报过这条消息了", error.getMessage());
    }

    @Test
    void reportingAProfileKeepsTheNameAvatarAndBio() {
        bad.setUserName("加V看片");
        bad.setUserProfile("广告");
        ChatReportRequest request = new ChatReportRequest();
        request.setUserId(BAD);
        request.setReason("improper");

        service.report(request, me);

        ChatReport saved = savedReport();
        assertEquals("user", saved.getTargetType());
        assertNull(saved.getMessageId());
        assertTrue(saved.getSnapshot().contains("加V看片"));
    }

    @Test
    void reportsNeedAReasonAndHaveADailyLimit() {
        assertThrows(BusinessException.class, () -> service.report(messageReport("whatever"), me));

        when(reportMapper.selectCount(any())).thenReturn(20L);
        BusinessException error = assertThrows(BusinessException.class, () -> service.report(messageReport("ad"), me));
        assertEquals("今天举报太多了，明天再来", error.getMessage());
    }

    // endregion

    // region 处理

    @Test
    void rejectingOnlyClosesTheReport() {
        when(reportMapper.selectById(77L)).thenReturn(pending(77L, "message"));

        service.handle(handle(77L, true, null), admin);

        List<Map<String, Object>> sets = reportUpdates();
        assertEquals(2, sets.getFirst().get("status"));
        assertEquals("reject", sets.get(1).get("result"));
        verify(chatService, never()).removeMessage(anyLong());
        verify(userService, never()).update(any(), any());
        // 举报的人知道没有违规
        List<Notification> sent = sentNotifications();
        assertEquals(1, sent.size());
        assertEquals(ME, sent.getFirst().getUserId());
        assertEquals("report", sent.getFirst().getType());
        assertEquals("rejected", sent.getFirst().getResult());
        assertEquals(77L, sent.getFirst().getRefId());
    }

    @Test
    void deletingTheMessageAndMutingForAWeek() {
        when(reportMapper.selectById(77L)).thenReturn(pending(77L, "message"));
        ChatReportHandleRequest request = handle(77L, false, "mute");
        request.setDeleteMessage(true);

        service.handle(request, admin);

        verify(chatService).removeMessage(400L);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<User>> userUpdate = ArgumentCaptor.forClass(Wrapper.class);
        verify(userService).update(any(), userUpdate.capture());
        Date until = (Date) WrapperConditions.sets(userUpdate.getValue()).get("chatBanUntil");
        long hours = Math.round((until.getTime() - System.currentTimeMillis()) / 3_600_000.0);
        assertEquals(7 * 24, hours);
        List<Map<String, Object>> sets = reportUpdates();
        assertEquals(1, sets.getFirst().get("status"));
        assertEquals("delete,mute", sets.get(1).get("result"));
    }

    @Test
    void clearingAProfileAndBanning() {
        when(reportMapper.selectById(77L)).thenReturn(pending(77L, "user"));
        ChatReportHandleRequest request = handle(77L, false, "ban");
        request.setClearProfile(true);

        service.handle(request, admin);

        verify(imageRefService).clearRefs(ImagePurposeEnum.AVATAR, BAD);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<User>> userUpdate = ArgumentCaptor.forClass(Wrapper.class);
        verify(userService, times(2)).update(any(), userUpdate.capture());
        assertTrue(WrapperConditions.sets(userUpdate.getAllValues().getFirst()).containsKey("userName"));
        assertEquals("ban", WrapperConditions.sets(userUpdate.getAllValues().get(1)).get("userRole"));
        assertEquals("clear,ban", reportUpdates().get(1).get("result"));
        // 通知里是清空之前的名字，只说处理了，不说怎么处罚的
        Notification sent = sentNotifications().getFirst();
        assertEquals("handled", sent.getResult());
        assertEquals("用户2", sent.getTitle());
        assertEquals("user", sent.getSubType());
        assertNull(sent.getContent());
    }

    @Test
    void adminsAreNotPunishedAndSomethingMustBeChosen() {
        bad.setUserRole("admin");
        when(reportMapper.selectById(77L)).thenReturn(pending(77L, "message"));

        assertEquals("不能处罚管理员", assertThrows(BusinessException.class,
                () -> service.handle(handle(77L, false, "ban"), admin)).getMessage());
        assertEquals("选一种处理方式", assertThrows(BusinessException.class,
                () -> service.handle(handle(77L, false, "none"), admin)).getMessage());
    }

    @Test
    void aReportIsHandledOnce() {
        ChatReport done = pending(77L, "message");
        done.setStatus(1);
        when(reportMapper.selectById(77L)).thenReturn(done);
        assertThrows(BusinessException.class, () -> service.handle(handle(77L, true, null), admin));

        // 另一个管理员刚好先处理了
        when(reportMapper.selectById(78L)).thenReturn(pending(78L, "message"));
        when(reportMapper.update(any(), any())).thenReturn(0);
        assertEquals("这条举报已经处理过了", assertThrows(BusinessException.class,
                () -> service.handle(handle(78L, true, null), admin)).getMessage());
    }

    @Test
    void otherReportsAboutTheSamePersonCanBeClosedTogether() {
        when(reportMapper.selectById(77L)).thenReturn(pending(77L, "message"));
        ChatReport mineAgain = pending(78L, "message");
        ChatReport someoneElses = pending(79L, "user");
        someoneElses.setReporterId(3L);
        ChatReport takenMeanwhile = pending(80L, "user");
        takenMeanwhile.setReporterId(4L);
        when(reportMapper.selectList(any())).thenReturn(List.of(mineAgain, someoneElses, takenMeanwhile));
        // 占住这条、写结果、另外三条（最后一条被别的管理员先处理了）
        when(reportMapper.update(any(), any())).thenReturn(1, 1, 1, 1, 0);
        ChatReportHandleRequest request = handle(77L, false, "mute");
        request.setIncludeOthers(true);

        service.handle(request, admin);

        List<Map<String, Object>> sets = reportUpdates();
        assertEquals(5, sets.size());
        assertEquals("together", sets.get(2).get("result"));
        assertEquals(1, sets.get(2).get("status"));
        // 每个举报的人只收一条；没结掉的那条不发
        assertEquals(List.of(ME, 3L), sentNotifications().stream().map(Notification::getUserId).toList());
    }

    @Test
    void anAdminsOwnReportSendsNoNotification() {
        ChatReport report = pending(77L, "message");
        report.setReporterId(ADMIN);
        when(reportMapper.selectById(77L)).thenReturn(report);

        service.handle(handle(77L, true, null), admin);

        assertTrue(sentNotifications().isEmpty());
    }

    @Test
    void aReportShowsTheChatAroundIt() {
        ChatReport report = pending(77L, "message");
        report.setSnapshot("{\"id\":400,\"type\":\"text\",\"content\":\"加我领资料\"}");
        when(reportMapper.selectById(77L)).thenReturn(report);
        when(userService.listByIds(anyCollection())).thenReturn(List.of(me, bad));
        when(reportMapper.selectMaps(any())).thenReturn(List.of(Map.of("targetUserId", BAD, "total", 3L,
                "reporters", 2L)));
        when(messageMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(message(399L, ME, "你好"))),
                new ArrayList<>(List.of(message(401L, BAD, "在吗"))));
        bad.setChatBanUntil(new Date(System.currentTimeMillis() + 60_000));

        ChatReportVO vo = service.getReport(77L);

        assertEquals("加我领资料", vo.getMessage().getContent());
        assertEquals("广告", vo.getReasonText());
        assertEquals(List.of(399L, 400L, 401L), vo.getContext().stream().map(m -> m.getId()).toList());
        assertEquals(3, vo.getTargetPending());
        assertEquals(2, vo.getTargetReporters());
        assertNotNull(vo.getTargetMutedUntil());
        assertEquals(BAD, vo.getTarget().getId());
    }

    // endregion

    private ChatReport savedReport() {
        ArgumentCaptor<ChatReport> saved = ArgumentCaptor.forClass(ChatReport.class);
        verify(reportMapper).insert(saved.capture());
        return saved.getValue();
    }

    private List<Notification> sentNotifications() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Notification>> captor = ArgumentCaptor.forClass(List.class);
        verify(notificationService, org.mockito.Mockito.atLeastOnce()).send(captor.capture());
        return captor.getAllValues().stream().flatMap(List::stream).toList();
    }

    private List<Map<String, Object>> reportUpdates() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<ChatReport>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(reportMapper, org.mockito.Mockito.atLeastOnce()).update(any(), captor.capture());
        return captor.getAllValues().stream().map(WrapperConditions::sets).toList();
    }

    private static ChatReportRequest messageReport(String reason) {
        ChatReportRequest request = new ChatReportRequest();
        request.setMessageId(400L);
        request.setReason(reason);
        return request;
    }

    private static ChatReportRequest messageReport(long messageId) {
        ChatReportRequest request = messageReport("other");
        request.setMessageId(messageId);
        return request;
    }

    private static ChatReportHandleRequest handle(long id, boolean reject, String penalty) {
        ChatReportHandleRequest request = new ChatReportHandleRequest();
        request.setId(id);
        request.setReject(reject);
        request.setPenalty(penalty);
        return request;
    }

    private static ChatReport pending(long id, String targetType) {
        ChatReport report = new ChatReport();
        report.setId(id);
        report.setReporterId(ME);
        report.setTargetType(targetType);
        report.setTargetUserId(BAD);
        report.setReason("ad");
        report.setStatus(0);
        if ("message".equals(targetType)) {
            report.setMessageId(400L);
            report.setConversationId(CONVERSATION);
        }
        return report;
    }

    private static ChatMessage message(long id, long senderId, String content) {
        ChatMessage message = new ChatMessage();
        message.setId(id);
        message.setConversationId(CONVERSATION);
        message.setSenderId(senderId);
        message.setType("text");
        message.setContent(content);
        message.setRecalled(0);
        message.setCreateTime(new Date());
        return message;
    }

    private static User user(long id, String role) {
        User user = new User();
        user.setId(id);
        user.setUserName("用户" + id);
        user.setUserRole(role);
        return user;
    }
}
