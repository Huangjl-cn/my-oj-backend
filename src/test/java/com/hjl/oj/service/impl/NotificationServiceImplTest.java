package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hjl.oj.mapper.NotificationMapper;
import com.hjl.oj.mapper.NotificationStateMapper;
import com.hjl.oj.model.entity.Notification;
import com.hjl.oj.model.entity.NotificationState;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.NotificationResultEnum;
import com.hjl.oj.model.enums.NotificationTypeEnum;
import com.hjl.oj.model.vo.NotificationListVO;
import com.hjl.oj.model.vo.NotificationVO;
import com.hjl.oj.realtime.RealtimeEvents;
import com.hjl.oj.realtime.RealtimeHub;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationServiceImplTest {

    private static final long ME = 1L;

    private final NotificationMapper notificationMapper = mock(NotificationMapper.class);

    private final NotificationStateMapper stateMapper = mock(NotificationStateMapper.class);

    private final RealtimeHub realtimeHub = mock(RealtimeHub.class);

    private final User me = new User();

    /**
     * 我的通知，新的在前
     */
    private final List<Notification> rows = new ArrayList<>();

    private NotificationServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new NotificationServiceImpl();
        ReflectionTestUtils.setField(service, "notificationMapper", notificationMapper);
        ReflectionTestUtils.setField(service, "stateMapper", stateMapper);
        ReflectionTestUtils.setField(service, "realtimeHub", realtimeHub);
        me.setId(ME);
        // 只取 id 的是「最新一条」，其他是一页
        when(notificationMapper.selectList(any())).thenAnswer(call -> {
            QueryWrapper<?> wrapper = call.getArgument(0);
            if ("id".equals(wrapper.getSqlSelect())) {
                return rows.isEmpty() ? List.of() : List.of(rows.getFirst());
            }
            return new ArrayList<>(rows);
        });
        rows.add(notification(30L));
        rows.add(notification(20L));
        rows.add(notification(10L));
    }

    @Test
    void sendingSavesItAndTellsTheRecipient() {
        Notification notification = Notification.of(5L, NotificationTypeEnum.FEEDBACK,
                NotificationResultEnum.FIXED, 40L);
        notification.setContent("改".repeat(300));
        when(notificationMapper.insert(any(Notification.class))).thenAnswer(call -> {
            ((Notification) call.getArgument(0)).setId(99L);
            return 1;
        });

        service.send(List.of(notification));

        verify(notificationMapper).insert(notification);
        assertEquals(256, notification.getContent().length());
        ArgumentCaptor<NotificationVO> pushed = ArgumentCaptor.forClass(NotificationVO.class);
        verify(realtimeHub).publish(eq(List.of(5L)), eq(RealtimeEvents.NOTIFICATION), pushed.capture());
        assertEquals(99L, pushed.getValue().getId());
        assertEquals("feedback", pushed.getValue().getType());
        assertEquals("fixed", pushed.getValue().getResult());
        assertFalse(pushed.getValue().getRead());
    }

    @Test
    void theListMarksWhatIReadAndCountsTheRest() {
        when(stateMapper.selectById(ME)).thenReturn(state(20L, 0L));
        when(notificationMapper.selectCount(any())).thenReturn(1L);

        NotificationListVO page = service.list(null, null, me);

        assertEquals(List.of(false, true, true), page.getRecords().stream().map(NotificationVO::getRead).toList());
        assertEquals(1, page.getUnread());
        assertFalse(page.getDone());
        assertFalse(page.getHasMore());

        NotificationListVO firstTwo = service.list(null, 2, me);
        assertEquals(2, firstTwo.getRecords().size());
        assertTrue(firstTwo.getHasMore());
    }

    @Test
    void itIsDoneUntilANewOneArrives() {
        when(stateMapper.selectById(ME)).thenReturn(state(30L, 30L));
        assertTrue(service.list(null, null, me).getDone());

        rows.addFirst(notification(40L));
        assertFalse(service.list(null, null, me).getDone());
    }

    @Test
    void readingMovesToTheLatestAndTellsMyOtherTabs() {
        service.markRead(me);

        // 第一次用：先建一行
        ArgumentCaptor<NotificationState> created = ArgumentCaptor.forClass(NotificationState.class);
        verify(stateMapper).insert(created.capture());
        assertEquals(ME, created.getValue().getUserId());
        assertEquals(30L, stateSets().get("readId"));
        verify(realtimeHub).publish(List.of(ME), RealtimeEvents.NOTIFICATION_STATE,
                Map.of("unread", 0, "done", false));
    }

    @Test
    void readingAgainChangesNothing() {
        when(stateMapper.selectById(ME)).thenReturn(state(30L, 0L));

        service.markRead(me);

        verify(stateMapper, never()).update(any(), any());
        verify(realtimeHub, never()).publish(any(), any(), any());
    }

    @Test
    void doneReadsEverythingAndCanBeMovedBack() {
        when(stateMapper.selectById(ME)).thenReturn(state(10L, 0L));

        service.setDone(true, me);
        Map<String, Object> done = stateSets();
        assertEquals(30L, done.get("doneId"));
        assertEquals(30L, done.get("readId"));
        verify(realtimeHub).publish(List.of(ME), RealtimeEvents.NOTIFICATION_STATE,
                Map.of("unread", 0, "done", true));

        when(notificationMapper.selectCount(any())).thenReturn(2L);
        service.setDone(false, me);
        assertEquals(0, stateSets().get("doneId"));
        verify(realtimeHub).publish(List.of(ME), RealtimeEvents.NOTIFICATION_STATE,
                Map.of("unread", 2, "done", false));
    }

    @Test
    void withoutNotificationsThereIsNothingToMark() {
        rows.clear();
        when(stateMapper.selectById(ME)).thenReturn(state(0L, 0L));

        assertTrue(service.markRead(me));
        assertTrue(service.setDone(true, me));

        verify(stateMapper, never()).update(any(), any());
        assertFalse(service.list(null, null, me).getDone());
    }

    @Test
    void removingAUserDeletesTheirNotifications() {
        service.removeUser(ME);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<Notification>> deleted = ArgumentCaptor.forClass(Wrapper.class);
        verify(notificationMapper).delete(deleted.capture());
        assertEquals(ME, WrapperConditions.eqs(deleted.getValue()).get("userId"));
        verify(stateMapper).deleteById(ME);
    }

    /**
     * 最后一次改 notification_state 写了什么
     */
    private Map<String, Object> stateSets() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<NotificationState>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(stateMapper, org.mockito.Mockito.atLeastOnce()).update(isNull(), captor.capture());
        Wrapper<NotificationState> last = captor.getAllValues().getLast();
        assertEquals(ME, WrapperConditions.eqs(last).get("userId"));
        return WrapperConditions.sets(last);
    }

    private static NotificationState state(long readId, long doneId) {
        NotificationState state = new NotificationState();
        state.setUserId(ME);
        state.setReadId(readId);
        state.setDoneId(doneId);
        return state;
    }

    private static Notification notification(long id) {
        Notification notification = Notification.of(ME, NotificationTypeEnum.REVIEW,
                NotificationResultEnum.APPROVED, 7L);
        notification.setId(id);
        assertNull(notification.getContent());
        return notification;
    }
}
