package com.hjl.oj.cleanup;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hjl.oj.mapper.CompanionTraceStepMapper;
import com.hjl.oj.mapper.CompanionTraceTurnMapper;
import com.hjl.oj.mapper.FriendRequestMapper;
import com.hjl.oj.mapper.NotificationMapper;
import com.hjl.oj.model.entity.CompanionTraceTurn;
import com.hjl.oj.model.entity.FriendRequest;
import com.hjl.oj.model.entity.Notification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class DataCleanerTest {

    private static final Date NOW = new Date(1_800_000_000_000L);

    private final CompanionTraceTurnMapper turnMapper = mock(CompanionTraceTurnMapper.class);

    private final CompanionTraceStepMapper stepMapper = mock(CompanionTraceStepMapper.class);

    private final NotificationMapper notificationMapper = mock(NotificationMapper.class);

    private final FriendRequestMapper friendRequestMapper = mock(FriendRequestMapper.class);

    private final DataCleanupProperties properties = new DataCleanupProperties();

    private DataCleaner cleaner;

    @BeforeEach
    void setUp() {
        properties.setPauseMillis(0);
        cleaner = new DataCleaner(turnMapper, stepMapper, notificationMapper, friendRequestMapper, properties);
        when(turnMapper.selectList(any(Wrapper.class))).thenReturn(List.of());
        when(notificationMapper.selectList(any(Wrapper.class))).thenReturn(List.of());
        when(friendRequestMapper.selectList(any(Wrapper.class))).thenReturn(List.of());
    }

    @Test
    void aDryRunOnlyCountsAndStopsAtTheFirstRowStillKept() {
        when(turnMapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                turn(1L, 10L, 100), turn(2L, 10L, 95), turn(3L, 10L, 10), turn(4L, 11L, 120)));
        when(stepMapper.selectCount(any(Wrapper.class))).thenReturn(7L);
        when(notificationMapper.selectList(any(Wrapper.class))).thenReturn(List.of(notice(5L, 200), notice(6L, 1)));
        when(friendRequestMapper.selectList(any(Wrapper.class))).thenReturn(List.of(request(8L)));

        DataCleaner.Report report = cleaner.run(NOW);

        assertTrue(report.dryRun());
        // 第 3 轮还没过期，后面的不看（id 和时间同序）
        assertEquals(2, report.traceTurns());
        assertEquals(7, report.traceSteps());
        assertEquals(1, report.notifications());
        assertEquals(1, report.friendRequests());
        verify(turnMapper, never()).deleteByIds(anyCollection());
        verify(stepMapper, never()).delete(any(Wrapper.class));
        verify(notificationMapper, never()).deleteByIds(anyCollection());
        verify(friendRequestMapper, never()).deleteByIds(anyCollection());
    }

    @Test
    void deletingOldTurnsHandsTheirPromptToTheFirstTurnLeft() {
        properties.setDryRun(false);
        when(turnMapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                turn(1L, 10L, 100), turn(2L, 10L, 95), turn(3L, 10L, 10)));
        CompanionTraceTurn next = new CompanionTraceTurn();
        next.setId(3L);
        next.setTools("[]");
        CompanionTraceTurn earlier = new CompanionTraceTurn();
        earlier.setSystemPrompt("旧的系统提示词");
        when(turnMapper.selectOne(any(Wrapper.class))).thenReturn(next, earlier);
        when(stepMapper.delete(any(Wrapper.class))).thenReturn(6);

        DataCleaner.Report report = cleaner.run(NOW);

        assertEquals(2, report.traceTurns());
        assertEquals(6, report.traceSteps());
        verify(turnMapper).deleteByIds(List.of(1L, 2L));
        ArgumentCaptor<UpdateWrapper<CompanionTraceTurn>> update = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(turnMapper).update(isNull(), update.capture());
        assertTrue(update.getValue().getSqlSet().contains("systemPrompt"));
        assertFalse(update.getValue().getSqlSet().contains("tools"));
        assertTrue(update.getValue().getParamNameValuePairs().containsValue("旧的系统提示词"));
    }

    @Test
    void deletesInBatchesAndStopsAtTheDailyCap() {
        properties.setDryRun(false);
        properties.setBatchSize(2);
        properties.setMaxRowsPerRun(3);
        when(notificationMapper.selectList(any(Wrapper.class)))
                .thenReturn(List.of(notice(1L, 200), notice(2L, 199)), List.of(notice(3L, 198)));
        when(friendRequestMapper.selectList(any(Wrapper.class))).thenReturn(List.of(request(8L), request(9L)),
                List.of());

        DataCleaner.Report report = cleaner.run(NOW);

        assertEquals(3, report.notifications());
        assertEquals(2, report.friendRequests());
        assertTrue(report.more());
        verify(notificationMapper).deleteByIds(List.of(1L, 2L));
        verify(notificationMapper).deleteByIds(List.of(3L));
        verify(friendRequestMapper).deleteByIds(List.of(8L, 9L));
    }

    @Test
    void oneTableFailingDoesNotStopTheOthers() {
        properties.setDryRun(false);
        when(turnMapper.selectList(any(Wrapper.class))).thenThrow(new RuntimeException("库断了"));
        when(notificationMapper.selectList(any(Wrapper.class))).thenReturn(List.of(notice(1L, 200)));

        DataCleaner.Report report = cleaner.run(NOW);

        assertEquals(0, report.traceTurns());
        assertEquals(1, report.notifications());
        verify(notificationMapper).deleteByIds(eq(List.of(1L)));
    }

    private static CompanionTraceTurn turn(long id, long conversationId, int daysAgo) {
        CompanionTraceTurn turn = new CompanionTraceTurn();
        turn.setId(id);
        turn.setConversationId(conversationId);
        turn.setStartTime(daysAgo(daysAgo));
        return turn;
    }

    private static Notification notice(long id, int daysAgo) {
        Notification notification = new Notification();
        notification.setId(id);
        notification.setCreateTime(daysAgo(daysAgo));
        return notification;
    }

    private static FriendRequest request(long id) {
        FriendRequest request = new FriendRequest();
        request.setId(id);
        return request;
    }

    private static Date daysAgo(int days) {
        return new Date(NOW.getTime() - TimeUnit.DAYS.toMillis(days));
    }
}
