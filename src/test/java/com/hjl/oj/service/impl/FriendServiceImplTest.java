package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.hjl.oj.chat.ChatProperties;
import com.hjl.oj.chat.ChatRestrictions;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.mapper.FriendRequestMapper;
import com.hjl.oj.mapper.FriendshipMapper;
import com.hjl.oj.mapper.UserBlockMapper;
import com.hjl.oj.model.entity.FriendRequest;
import com.hjl.oj.model.entity.Friendship;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.entity.UserBlock;
import com.hjl.oj.model.enums.FriendRequestStatusEnum;
import com.hjl.oj.model.vo.FriendVO;
import com.hjl.oj.model.vo.UserCardVO;
import com.hjl.oj.realtime.RealtimeEvents;
import com.hjl.oj.realtime.RealtimeHub;
import com.hjl.oj.service.ChatService;
import com.hjl.oj.service.ContentShareService;
import com.hjl.oj.service.QuestionSubmitService;
import com.hjl.oj.service.RelationService;
import com.hjl.oj.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FriendServiceImplTest {

    private static final long ME = 1L;

    private static final long OTHER = 2L;

    private final FriendRequestMapper requestMapper = mock(FriendRequestMapper.class);

    private final FriendshipMapper friendshipMapper = mock(FriendshipMapper.class);

    private final UserBlockMapper blockMapper = mock(UserBlockMapper.class);

    private final RelationService relationService = mock(RelationService.class);

    private final ChatService chatService = mock(ChatService.class);

    private final UserService userService = mock(UserService.class);

    private final QuestionSubmitService submitService = mock(QuestionSubmitService.class);

    private final RealtimeHub realtimeHub = mock(RealtimeHub.class);

    private final ContentShareService shareService = mock(ContentShareService.class);

    private final ChatRestrictions restrictions = mock(ChatRestrictions.class);

    private final ChatProperties properties = new ChatProperties();

    private final User me = user(ME, "我");

    private FriendServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new FriendServiceImpl();
        ReflectionTestUtils.setField(service, "friendRequestMapper", requestMapper);
        ReflectionTestUtils.setField(service, "friendshipMapper", friendshipMapper);
        ReflectionTestUtils.setField(service, "userBlockMapper", blockMapper);
        ReflectionTestUtils.setField(service, "relationService", relationService);
        ReflectionTestUtils.setField(service, "chatService", chatService);
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "questionSubmitService", submitService);
        ReflectionTestUtils.setField(service, "realtimeHub", realtimeHub);
        ReflectionTestUtils.setField(service, "contentShareService", shareService);
        ReflectionTestUtils.setField(service, "chatProperties", properties);
        ReflectionTestUtils.setField(service, "chatRestrictions", restrictions);
        when(userService.getById(anyLong())).thenAnswer(call -> user(call.getArgument(0), "用户"));
        when(requestMapper.selectCount(any())).thenReturn(0L);
        when(submitService.countSolvedByUsers(anyCollection())).thenReturn(Map.of());
    }

    // region 申请

    @Test
    void youCannotAddYourself() {
        assertThrows(BusinessException.class, () -> service.sendRequest(ME, me));
    }

    @Test
    void someoneWhoBlockedMeDoesNotGetRequests() {
        when(relationService.hasBlocked(OTHER, ME)).thenReturn(true);

        BusinessException error = assertThrows(BusinessException.class, () -> service.sendRequest(OTHER, me));

        assertEquals("对方不接收你的好友申请", error.getMessage());
    }

    @Test
    void alreadyFriendsIsFine() {
        when(relationService.isFriend(ME, OTHER)).thenReturn(true);

        assertEquals("friends", service.sendRequest(OTHER, me));
        verify(requestMapper, never()).insert(any(FriendRequest.class));
    }

    @Test
    void aRequestFromThemMakesUsFriendsRightAway() {
        when(relationService.pendingRequest(OTHER, ME)).thenReturn(request(7L, OTHER, ME, new Date()));

        assertEquals("friends", service.sendRequest(OTHER, me));

        verify(friendshipMapper, times(2)).insert(any(Friendship.class));
        verify(chatService).addSystemMessage(ME, OTHER, "你们已经是好友了");
        verify(realtimeHub).publish(eq(List.of(OTHER, ME)), eq(RealtimeEvents.FRIEND), eq(Map.of("kind", "added")));
    }

    @Test
    void aPendingRequestIsNotSentTwice() {
        when(relationService.pendingRequest(ME, OTHER)).thenReturn(request(7L, ME, OTHER, new Date()));

        assertEquals("sent", service.sendRequest(OTHER, me));
        verify(requestMapper, never()).insert(any(FriendRequest.class));
    }

    @Test
    void afterBeingIgnoredYouWaitAFewDays() {
        when(requestMapper.exists(any())).thenReturn(true);

        BusinessException error = assertThrows(BusinessException.class, () -> service.sendRequest(OTHER, me));

        assertEquals("刚申请过，过几天再试", error.getMessage());
    }

    @Test
    void requestsPerDayAreLimited() {
        when(requestMapper.selectCount(any())).thenReturn(20L);

        BusinessException error = assertThrows(BusinessException.class, () -> service.sendRequest(OTHER, me));

        assertEquals("今天申请太多了，明天再来", error.getMessage());
    }

    @Test
    void aMutedOrPausedUserCannotAskButCanStillAccept() {
        me.setChatBanUntil(new Date(System.currentTimeMillis() + 60_000));
        BusinessException muted = assertThrows(BusinessException.class, () -> service.sendRequest(OTHER, me));
        assertTrue(muted.getMessage().startsWith("你被禁止私信到 "));

        me.setChatBanUntil(null);
        when(restrictions.isPaused(ME)).thenReturn(true);
        BusinessException paused = assertThrows(BusinessException.class, () -> service.sendRequest(OTHER, me));
        assertEquals(ChatRestrictions.PAUSED_REQUEST, paused.getMessage());
        verify(requestMapper, never()).insert(any(FriendRequest.class));

        // 对方先申请过：照样直接成为好友
        when(relationService.pendingRequest(OTHER, ME)).thenReturn(request(7L, OTHER, ME, new Date()));
        assertEquals("friends", service.sendRequest(OTHER, me));
    }

    @Test
    void aNewRequestIsSavedAndTheyAreTold() {
        assertEquals("sent", service.sendRequest(OTHER, me));

        ArgumentCaptor<FriendRequest> saved = ArgumentCaptor.forClass(FriendRequest.class);
        verify(requestMapper).insert(saved.capture());
        assertEquals("1:2", saved.getValue().getPendingKey());
        assertEquals(FriendRequestStatusEnum.PENDING.getValue(), saved.getValue().getStatus());
        verify(realtimeHub).publish(List.of(OTHER), RealtimeEvents.FRIEND, Map.of("kind", "request"));
    }

    @Test
    void acceptingMakesFriendsAndSaysSoInTheChat() {
        when(requestMapper.selectById(7L)).thenReturn(request(7L, OTHER, ME, new Date()));

        assertTrue(service.handleRequest(7L, true, me));

        verify(friendshipMapper, times(2)).insert(any(Friendship.class));
        verify(chatService).addSystemMessage(ME, OTHER, "你们已经是好友了");
        assertTrue(requestUpdates().stream().anyMatch(set ->
                Integer.valueOf(FriendRequestStatusEnum.ACCEPTED.getValue()).equals(set.get("status"))
                        && set.containsKey("pendingKey") && set.get("pendingKey") == null));
    }

    @Test
    void ignoringTellsNobody() {
        when(requestMapper.selectById(7L)).thenReturn(request(7L, OTHER, ME, new Date()));

        assertTrue(service.handleRequest(7L, false, me));

        verify(friendshipMapper, never()).insert(any(Friendship.class));
        verify(realtimeHub, never()).publish(any(), any(), any());
        assertEquals(FriendRequestStatusEnum.IGNORED.getValue(), requestUpdates().get(0).get("status"));
    }

    @Test
    void someoneElsesRequestIsNotFound() {
        when(requestMapper.selectById(7L)).thenReturn(request(7L, OTHER, 3L, new Date()));

        BusinessException error = assertThrows(BusinessException.class, () -> service.handleRequest(7L, true, me));

        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), error.getCode());
    }

    @Test
    void anExpiredRequestCannotBeAccepted() {
        FriendRequest old = request(7L, OTHER, ME, new Date(0));
        when(requestMapper.selectById(7L)).thenReturn(old);
        when(relationService.isExpired(old)).thenReturn(true);

        BusinessException error = assertThrows(BusinessException.class, () -> service.handleRequest(7L, true, me));

        assertEquals("申请已过期", error.getMessage());
        verify(friendshipMapper, never()).insert(any(Friendship.class));
    }

    // endregion

    // region 好友

    @Test
    void deletingAFriendGoesBackToOneMessageEach() {
        assertTrue(service.deleteFriend(OTHER, me));

        verify(friendshipMapper).delete(any());
        verify(chatService).resetGreetings(ME, OTHER);
        // 互相分享的笔记、题单也看不了了
        verify(shareService).removeBetween(ME, OTHER);
        verify(realtimeHub).publish(List.of(ME), RealtimeEvents.FRIEND, Map.of("kind", "removed"));
    }

    @Test
    void blockingAlsoUnfriends() {
        assertTrue(service.block(OTHER, me));

        ArgumentCaptor<UserBlock> saved = ArgumentCaptor.forClass(UserBlock.class);
        verify(blockMapper).insert(saved.capture());
        assertEquals(OTHER, saved.getValue().getBlockedId());
        verify(friendshipMapper).delete(any());
        verify(chatService).resetGreetings(ME, OTHER);
        verify(shareService).removeBetween(ME, OTHER);
    }

    @Test
    void deletingAUserRemovesTheirShares() {
        service.removeUser(OTHER);

        verify(shareService).removeUser(OTHER);
        verify(chatService).removeUser(OTHER);
    }

    @Test
    void remarksHaveALimitAndCanBeCleared() {
        Friendship row = new Friendship();
        row.setId(9L);
        when(friendshipMapper.selectOne(any())).thenReturn(row);

        assertThrows(BusinessException.class, () -> service.setRemark(OTHER, "一二三四五六七八九十一二三四五六七八九十一", me));

        service.setRemark(OTHER, "  ", me);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<Friendship>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(friendshipMapper).update(any(), captor.capture());
        Map<String, Object> set = WrapperConditions.sets(captor.getValue());
        assertTrue(set.containsKey("remark"));
        assertNull(set.get("remark"));
    }

    @Test
    void friendsAreSortedByTheNameIShow() {
        when(friendshipMapper.selectList(any())).thenReturn(List.of(
                friendship(3L, null), friendship(4L, "阿乐"), friendship(5L, null)));
        when(userService.listByIds(anyCollection())).thenReturn(List.of(
                user(3L, "张三"), user(4L, "王五"), user(5L, "李四")));

        List<FriendVO> friends = service.listFriends(me);

        assertEquals(List.of(4L, 5L, 3L), friends.stream().map(FriendVO::getUserId).toList());
        assertEquals("阿乐", friends.get(0).getRemark());
    }

    // endregion

    // region 用户卡片

    @Test
    void aCardShowsHowWeAreRelated() {
        Friendship friendship = friendship(OTHER, "老同学");
        when(relationService.friendships(eq(ME), anyCollection())).thenReturn(Map.of(OTHER, friendship));
        when(submitService.countSolvedByUsers(anyCollection())).thenReturn(Map.of(OTHER, 12L));

        UserCardVO card = service.getCard(OTHER, me);

        assertTrue(card.getFriend());
        assertEquals("老同学", card.getRemark());
        assertEquals(12L, card.getSolvedCount());
        assertFalse(card.getSelf());
    }

    @Test
    void searchingByAccountFindsNothingQuietly() {
        when(userService.getOne(any(), anyBoolean())).thenReturn(null);

        assertNull(service.findByAccount("nobody", me));
        assertThrows(BusinessException.class, () -> service.findByAccount("  ", me));
    }

    // endregion

    private List<Map<String, Object>> requestUpdates() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<FriendRequest>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(requestMapper, atLeastOnce()).update(any(), captor.capture());
        return captor.getAllValues().stream().map(WrapperConditions::sets).toList();
    }

    private static FriendRequest request(long id, long from, long to, Date createTime) {
        FriendRequest request = new FriendRequest();
        request.setId(id);
        request.setFromUserId(from);
        request.setToUserId(to);
        request.setStatus(FriendRequestStatusEnum.PENDING.getValue());
        request.setPendingKey(from + ":" + to);
        request.setCreateTime(createTime);
        return request;
    }

    private static Friendship friendship(long friendId, String remark) {
        Friendship row = new Friendship();
        row.setUserId(ME);
        row.setFriendId(friendId);
        row.setRemark(remark);
        row.setCreateTime(new Date());
        return row;
    }

    private static User user(long id, String name) {
        User user = new User();
        user.setId(id);
        user.setUserName(name);
        user.setUserRole("user");
        return user;
    }
}
