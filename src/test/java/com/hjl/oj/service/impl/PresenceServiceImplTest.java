package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hjl.oj.mapper.FriendshipMapper;
import com.hjl.oj.model.entity.Friendship;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.FriendPresenceVO;
import com.hjl.oj.realtime.RealtimeEvents;
import com.hjl.oj.realtime.RealtimeHub;
import com.hjl.oj.realtime.RealtimeProperties;
import com.hjl.oj.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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

class PresenceServiceImplTest {

    private static final long ME = 1L;

    private static final long FRIEND = 2L;

    private static final long SHY = 3L;

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /**
     * 现在：2026-12-08 10:00（北京时间）
     */
    private static final long NOW = at(LocalDateTime.of(2026, 12, 8, 10, 0)).getTime();

    private final RealtimeHub hub = mock(RealtimeHub.class);

    private final FriendshipMapper friendshipMapper = mock(FriendshipMapper.class);

    private final UserService userService = mock(UserService.class);

    private final ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);

    private final Map<Long, User> users = new HashMap<>();

    private final Set<Long> connected = new HashSet<>();

    /**
     * 排着的「到时检查」，按排上的顺序
     */
    private final List<Runnable> checks = new ArrayList<>();

    private final List<ScheduledFuture<?>> futures = new ArrayList<>();

    /**
     * 推出去的 presence：[收的人, 内容]
     */
    private final List<Object[]> pushed = new ArrayList<>();

    private PresenceServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new PresenceServiceImpl();
        RealtimeProperties properties = new RealtimeProperties();
        ReflectionTestUtils.setField(service, "realtimeHub", hub);
        ReflectionTestUtils.setField(service, "realtimeProperties", properties);
        ReflectionTestUtils.setField(service, "friendshipMapper", friendshipMapper);
        ReflectionTestUtils.setField(service, "userService", userService);
        service.setScheduler(scheduler);
        service.setWorker(Runnable::run);
        service.setClock(() -> NOW, ZONE);

        users.put(ME, user(ME, 1, null));
        users.put(FRIEND, user(FRIEND, 1, null));
        users.put(SHY, user(SHY, 0, null));
        when(userService.getById(anyLong())).thenAnswer(call -> users.get((Long) call.getArgument(0)));
        when(userService.listByIds(anyCollection())).thenAnswer(call -> {
            Collection<?> ids = call.getArgument(0);
            return ids.stream().map(users::get).filter(Objects::nonNull).toList();
        });
        when(hub.connectionCount(anyLong())).thenAnswer(call -> connected.contains((Long) call.getArgument(0)) ? 1 : 0);
        when(scheduler.schedule(any(Runnable.class), anyLong(), any(TimeUnit.class))).thenAnswer(call -> {
            checks.add(call.getArgument(0));
            ScheduledFuture<?> future = mock(ScheduledFuture.class);
            futures.add(future);
            return future;
        });
        org.mockito.Mockito.doAnswer(call -> {
            Collection<Long> targets = call.getArgument(0);
            targets.forEach(target -> pushed.add(new Object[]{target, call.getArgument(2)}));
            return null;
        }).when(hub).publish(anyCollection(), eq(RealtimeEvents.PRESENCE), any());
    }

    // region 上线、下线

    @Test
    void comingOnlineTellsFriendsWhoHaveTheSiteOpen() {
        friends(FRIEND, SHY, 9L);
        connected.addAll(List.of(FRIEND, SHY));

        service.firstConnected(ME);

        assertTrue(service.isOnline(ME));
        verify(userService).update(any(UpdateWrapper.class));
        // 关了在线状态的 SHY 看不到别人；9 没开着网站
        assertEquals(1, pushed.size());
        assertEquals(FRIEND, pushed.get(0)[0]);
        FriendPresenceVO presence = (FriendPresenceVO) pushed.get(0)[1];
        assertEquals(ME, presence.getUserId());
        assertTrue(presence.getOnline());
        assertNull(presence.getLastSeenDays());
    }

    @Test
    void someoneWhoHidesTheirStatusTellsNobody() {
        friends(FRIEND);
        connected.add(FRIEND);

        service.firstConnected(SHY);

        assertTrue(service.isOnline(SHY));
        assertTrue(pushed.isEmpty());
    }

    @Test
    void leavingWaitsBeforeGoingOffline() {
        friends(FRIEND);
        connected.add(FRIEND);
        service.firstConnected(ME);
        pushed.clear();

        service.lastDisconnected(ME);
        assertTrue(service.isOnline(ME), "等的时候还算在线");
        verify(scheduler).schedule(any(Runnable.class), eq(60L), eq(TimeUnit.SECONDS));
        assertTrue(pushed.isEmpty());

        checks.get(0).run();

        assertFalse(service.isOnline(ME));
        FriendPresenceVO presence = (FriendPresenceVO) pushed.get(0)[1];
        assertFalse(presence.getOnline());
        assertEquals(0, presence.getLastSeenDays());
        verify(userService, times(2)).update(any(UpdateWrapper.class));
    }

    @Test
    void comingBackInTimeIsNotLeaving() {
        friends(FRIEND);
        connected.add(FRIEND);
        service.firstConnected(ME);
        pushed.clear();

        service.lastDisconnected(ME);
        service.firstConnected(ME);

        verify(futures.get(0)).cancel(false);
        // 取消晚了、检查照样跑了：不算下线
        checks.get(0).run();
        assertTrue(service.isOnline(ME));
        assertTrue(pushed.isEmpty());
        verify(userService, times(1)).update(any(UpdateWrapper.class));
    }

    @Test
    void anOldCheckDoesNotEndANewerWait() {
        service.firstConnected(ME);
        service.lastDisconnected(ME);
        service.firstConnected(ME);
        service.lastDisconnected(ME);

        checks.get(0).run();
        assertTrue(service.isOnline(ME), "第一次的检查已经过时");

        checks.get(1).run();
        assertFalse(service.isOnline(ME));
    }

    @Test
    void aConnectionThatCameBackBeforeItsNoticeKeepsThemOnline() {
        service.firstConnected(ME);
        service.lastDisconnected(ME);
        connected.add(ME);

        checks.get(0).run();

        assertTrue(service.isOnline(ME));
    }

    @Test
    void leavingTwiceWaitsOnce() {
        service.firstConnected(ME);
        service.lastDisconnected(ME);
        service.lastDisconnected(ME);
        assertEquals(1, checks.size());
    }

    @Test
    void afterShutdownNothingChanges() {
        service.firstConnected(ME);
        service.stop();

        assertFalse(service.isOnline(ME));
        service.firstConnected(FRIEND);
        assertFalse(service.isOnline(FRIEND));
        verify(hub).setConnectionListener(null);
        // 上线时写一次，停机时把还在线的人写一次
        verify(userService, times(2)).update(any(UpdateWrapper.class));
    }

    // endregion

    // region 好友列表

    @Test
    void friendsShowOnlineOrTheDayTheyWereLastSeen() {
        users.put(4L, user(4L, 1, at(LocalDateTime.of(2026, 12, 7, 23, 50))));
        users.put(5L, user(5L, 1, at(LocalDateTime.of(2026, 12, 8, 0, 10))));
        users.put(6L, user(6L, 1, at(LocalDateTime.of(2026, 11, 1, 12, 0))));
        users.put(7L, user(7L, 1, null));
        friends(FRIEND, SHY, 4L, 5L, 6L, 7L);
        service.firstConnected(FRIEND);
        service.firstConnected(SHY);

        Map<Long, FriendPresenceVO> list = byId(service.listFriends(users.get(ME)));

        assertTrue(list.get(FRIEND).getOnline());
        assertFalse(list.containsKey(SHY), "关了在线状态的人不列出来");
        assertEquals(1, list.get(4L).getLastSeenDays(), "昨天 23:50 是昨天");
        assertEquals(0, list.get(5L).getLastSeenDays());
        assertFalse(list.containsKey(6L), "超过 30 天不显示");
        assertFalse(list.containsKey(7L), "不知道就不显示");
    }

    @Test
    void someoneWhoHidesTheirStatusSeesNoOne() {
        friends(FRIEND);
        service.firstConnected(FRIEND);

        assertTrue(service.listFriends(users.get(SHY)).isEmpty());
    }

    @Test
    void daysAreCountedByTheCalendar() {
        assertEquals(0, service.daysSince(at(LocalDateTime.of(2026, 12, 8, 0, 0))));
        assertEquals(1, service.daysSince(at(LocalDateTime.of(2026, 12, 7, 23, 59))));
        assertEquals(30, service.daysSince(at(LocalDateTime.of(2026, 11, 8, 12, 0))));
        assertNull(service.daysSince(at(LocalDateTime.of(2026, 11, 7, 12, 0))));
        assertEquals(0, service.daysSince(at(LocalDateTime.of(2026, 12, 9, 1, 0))), "时钟不准时不出负数");
        assertNull(service.daysSince(null));
    }

    // endregion

    // region 改开关

    @Test
    void hidingTellsFriendsTheyCanNoLongerSeeMe() {
        friends(FRIEND);
        connected.add(FRIEND);
        service.firstConnected(ME);
        pushed.clear();
        users.put(ME, user(ME, 0, null));

        service.settingChanged(ME);

        FriendPresenceVO self = presenceTo(ME);
        assertEquals(ME, self.getUserId());
        assertNull(self.getOnline(), "我自己的其他标签页：重新拉");
        FriendPresenceVO toFriend = presenceTo(FRIEND);
        assertEquals(ME, toFriend.getUserId());
        assertNull(toFriend.getOnline(), "好友那边：看不到了");
    }

    @Test
    void showingAgainTellsFriendsWhereIAm() {
        friends(FRIEND);
        connected.add(FRIEND);
        service.firstConnected(ME);
        pushed.clear();

        service.settingChanged(ME);

        assertTrue(presenceTo(FRIEND).getOnline());
    }

    @Test
    void nobodyIsToldWhenNoFriendIsAround() {
        friends(FRIEND);

        service.settingChanged(ME);

        verify(hub, never()).publish(eq(List.of(FRIEND)), any(), any());
        assertEquals(1, pushed.size(), "只有我自己的标签页");
    }

    // endregion

    private void friends(Long... ids) {
        List<Friendship> rows = new ArrayList<>();
        for (Long id : ids) {
            Friendship row = new Friendship();
            row.setFriendId(id);
            rows.add(row);
        }
        when(friendshipMapper.selectList(any())).thenReturn(rows);
    }

    private FriendPresenceVO presenceTo(long target) {
        return pushed.stream()
                .filter(entry -> (Long) entry[0] == target)
                .map(entry -> (FriendPresenceVO) entry[1])
                .findFirst()
                .orElseThrow();
    }

    private static Map<Long, FriendPresenceVO> byId(List<FriendPresenceVO> list) {
        Map<Long, FriendPresenceVO> map = new HashMap<>();
        list.forEach(presence -> map.put(presence.getUserId(), presence));
        return map;
    }

    private static User user(long id, int showOnline, Date lastSeen) {
        User user = new User();
        user.setId(id);
        user.setShowOnline(showOnline);
        user.setLastSeenTime(lastSeen);
        return user;
    }

    private static Date at(LocalDateTime time) {
        return Date.from(time.atZone(ZONE).toInstant());
    }
}
