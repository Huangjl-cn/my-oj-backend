package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.hjl.oj.chat.ChatImages;
import com.hjl.oj.chat.ChatProperties;
import com.hjl.oj.chat.ChatRateLimiter;
import com.hjl.oj.chat.ChatRestrictions;
import com.hjl.oj.chat.SensitiveWordFilter;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.mapper.ChatConversationMapper;
import com.hjl.oj.mapper.ChatMemberMapper;
import com.hjl.oj.mapper.ChatMessageMapper;
import com.hjl.oj.mapper.ChatReactionMapper;
import com.hjl.oj.model.dto.chat.ChatConversationUpdateRequest;
import com.hjl.oj.model.dto.chat.ChatSendRequest;
import com.hjl.oj.model.dto.chat.ConversationUnreadRow;
import com.hjl.oj.model.dto.chat.UnreadRange;
import com.hjl.oj.model.entity.ChatConversation;
import com.hjl.oj.model.entity.ChatMember;
import com.hjl.oj.model.entity.ChatMessage;
import com.hjl.oj.model.entity.ChatReaction;
import com.hjl.oj.model.entity.Friendship;
import com.hjl.oj.model.entity.Image;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ChatCardTypeEnum;
import com.hjl.oj.model.vo.ChatMessageVO;
import com.hjl.oj.model.vo.ChatReactionVO;
import com.hjl.oj.model.vo.ChatUnreadVO;
import com.hjl.oj.model.vo.ConversationVO;
import com.hjl.oj.realtime.RealtimeEvents;
import com.hjl.oj.realtime.RealtimeHub;
import com.hjl.oj.service.ChatCardService;
import com.hjl.oj.service.ContentShareService;
import com.hjl.oj.service.NotificationService;
import com.hjl.oj.service.RelationService;
import com.hjl.oj.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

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

class ChatServiceImplTest {

    private static final long ME = 1L;

    private static final long PEER = 2L;

    private static final long CONVERSATION = 10L;

    private static final String IMAGE_URL = "/img/check/chat/2026/12/0123456789abcdef0123456789abcdef.webp";

    private final ChatConversationMapper conversationMapper = mock(ChatConversationMapper.class);

    private final ChatMemberMapper memberMapper = mock(ChatMemberMapper.class);

    private final ChatMessageMapper messageMapper = mock(ChatMessageMapper.class);

    private final RelationService relationService = mock(RelationService.class);

    private final UserService userService = mock(UserService.class);

    private final RealtimeHub realtimeHub = mock(RealtimeHub.class);

    private final SensitiveWordFilter filter = mock(SensitiveWordFilter.class);

    private final ChatCardService cardService = mock(ChatCardService.class);

    private final ContentShareService shareService = mock(ContentShareService.class);

    private final ChatReactionMapper reactionMapper = mock(ChatReactionMapper.class);

    private final ChatRestrictions restrictions = mock(ChatRestrictions.class);

    private final NotificationService notificationService = mock(NotificationService.class);

    private final ChatImages chatImages = mock(ChatImages.class);

    private final ChatProperties properties = new ChatProperties();

    private final List<ChatMember> members = new ArrayList<>();

    private final User me = user(ME);

    private final User peer = user(PEER);

    private ChatMember mine;

    private ChatMember theirs;

    private ChatServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ChatServiceImpl();
        ReflectionTestUtils.setField(service, "conversationMapper", conversationMapper);
        ReflectionTestUtils.setField(service, "memberMapper", memberMapper);
        ReflectionTestUtils.setField(service, "messageMapper", messageMapper);
        ReflectionTestUtils.setField(service, "relationService", relationService);
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "realtimeHub", realtimeHub);
        ReflectionTestUtils.setField(service, "rateLimiter", new ChatRateLimiter());
        ReflectionTestUtils.setField(service, "sensitiveWordFilter", filter);
        ReflectionTestUtils.setField(service, "chatProperties", properties);
        ReflectionTestUtils.setField(service, "chatCardService", cardService);
        ReflectionTestUtils.setField(service, "contentShareService", shareService);
        ReflectionTestUtils.setField(service, "reactionMapper", reactionMapper);
        ReflectionTestUtils.setField(service, "chatRestrictions", restrictions);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        ReflectionTestUtils.setField(service, "chatImages", chatImages);

        mine = member(100L, CONVERSATION, ME, PEER);
        theirs = member(200L, CONVERSATION, PEER, ME);
        theirs.setHidden(1);
        members.add(mine);
        members.add(theirs);
        when(memberMapper.selectOne(any())).thenAnswer(call -> findMember(call.getArgument(0)));
        when(memberMapper.selectCount(any())).thenReturn(0L);
        when(userService.getById(PEER)).thenReturn(peer);
        when(filter.mask(any())).thenAnswer(call -> call.getArgument(0));
        when(messageMapper.insert(any(ChatMessage.class))).thenAnswer(call -> {
            ((ChatMessage) call.getArgument(0)).setId(500L);
            return 1;
        });
    }

    // region 陌生人规则

    @Test
    void theFirstMessageToAStrangerIsAGreeting() {
        ChatMessageVO sent = service.sendMessage(send("你好"), me);

        assertEquals(500L, sent.getId());
        assertEquals("你好", sent.getContent());
        Map<String, Object> mineSet = memberUpdate(100L);
        assertEquals(1, mineSet.get("hasSent"));
        assertEquals(500L, mineSet.get("lastReadId"));
        assertNotNull(mineSet.get("greetTime"));
        // 对方那边的会话出现在列表里
        assertEquals(0, memberUpdate(200L).get("hidden"));
        verify(realtimeHub).publish(eq(List.of(ME, PEER)), eq(RealtimeEvents.MESSAGE), any());
    }

    @Test
    void aSecondMessageWaitsForTheReply() {
        mine.setHasSent(1);

        BusinessException error = assertThrows(BusinessException.class, () -> service.sendMessage(send("在吗"), me));

        assertEquals("对方回复前只能发一条", error.getMessage());
        verify(messageMapper, never()).insert(any(ChatMessage.class));
    }

    @Test
    void replyingToAStrangerOpensTheChat() {
        theirs.setHasSent(1);

        service.sendMessage(send("你好呀"), me);

        assertFalse(memberUpdate(100L).containsKey("greetTime"));
    }

    @Test
    void friendsOnlyPeopleRefuseStrangers() {
        peer.setMessagePermission("friends");

        BusinessException error = assertThrows(BusinessException.class, () -> service.sendMessage(send("hi"), me));

        assertEquals("对方只接收好友的消息", error.getMessage());
    }

    @Test
    void greetingsPerDayAreLimited() {
        when(memberMapper.selectCount(any())).thenReturn(20L);

        BusinessException error = assertThrows(BusinessException.class, () -> service.sendMessage(send("hi"), me));

        assertEquals("今天打招呼的人太多了，明天再来", error.getMessage());
    }

    @Test
    void someoneWhoBlockedMeDoesNotGetMessages() {
        when(relationService.isFriend(ME, PEER)).thenReturn(true);
        when(relationService.hasBlocked(PEER, ME)).thenReturn(true);

        BusinessException error = assertThrows(BusinessException.class, () -> service.sendMessage(send("hi"), me));

        assertEquals("对方不接收你的消息", error.getMessage());
    }

    @Test
    void aDeletedAccountGetsNothing() {
        when(userService.getById(PEER)).thenReturn(null);

        BusinessException error = assertThrows(BusinessException.class, () -> service.sendMessage(send("hi"), me));

        assertEquals("对方的账号已注销", error.getMessage());
    }

    // endregion

    // region 发送

    @Test
    void friendsChatFreelyUpToTheRateLimit() {
        when(relationService.isFriend(ME, PEER)).thenReturn(true);
        properties.setMessagesPerMinute(2);

        service.sendMessage(send("1"), me);
        service.sendMessage(send("2"), me);
        BusinessException error = assertThrows(BusinessException.class, () -> service.sendMessage(send("3"), me));

        assertEquals(ErrorCode.CHAT_RATE_LIMITED.getCode(), error.getCode());
    }

    @Test
    void aRetryWithTheSameClientIdReturnsTheSavedMessage() {
        ChatMessage saved = message(400L, ME, "你好");
        saved.setClientId("c-1");
        when(messageMapper.selectOne(any())).thenReturn(saved);
        ChatSendRequest request = send("你好");
        request.setClientId("c-1");

        ChatMessageVO result = service.sendMessage(request, me);

        assertEquals(400L, result.getId());
        verify(messageMapper, never()).insert(any(ChatMessage.class));
    }

    @Test
    void sensitiveWordsAreMasked() {
        when(filter.mask("来玩博彩")).thenReturn("来玩**");

        assertEquals("来玩**", service.sendMessage(send("来玩博彩"), me).getContent());
    }

    @Test
    void emptyAndTooLongMessagesAreRefused() {
        assertThrows(BusinessException.class, () -> service.sendMessage(send("  "), me));
        properties.setMaxMessageLength(5);
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.sendMessage(send("123456"), me));
        assertEquals("一条消息最多 5 字", error.getMessage());
    }

    @Test
    void onlyMembersCanSend() {
        ChatSendRequest request = send("hi");
        request.setConversationId(99L);

        BusinessException error = assertThrows(BusinessException.class, () -> service.sendMessage(request, me));

        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), error.getCode());
    }

    // endregion

    // region 卡片

    @Test
    void theFirstMessageToAStrangerCannotBeACard() {
        BusinessException error = assertThrows(BusinessException.class, () -> sendCard(ChatCardTypeEnum.QUESTION));

        assertEquals("第一条消息只能是文字", error.getMessage());
        verify(messageMapper, never()).insert(any(ChatMessage.class));
    }

    @Test
    void publicCardsCanBeSentOnceAStrangerReplied() {
        mine.setHasSent(1);
        theirs.setHasSent(1);

        ChatMessageVO sent = sendCard(ChatCardTypeEnum.SUBMISSION);

        assertEquals("card", sent.getType());
        assertEquals("submission", sent.getCardType());
        assertEquals("看看我这个", sent.getContent());
        // 两边各推各的（卡片按看的人算）
        verify(realtimeHub).publish(eq(List.of(ME)), eq(RealtimeEvents.MESSAGE), any());
        verify(realtimeHub).publish(eq(List.of(PEER)), eq(RealtimeEvents.MESSAGE), any());
        verify(shareService, never()).grant(any(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void replyingToAStrangerWithACardIsFine() {
        theirs.setHasSent(1);

        assertEquals("question", sendCard(ChatCardTypeEnum.QUESTION).getCardType());
    }

    @Test
    void notesOnlyGoToFriends() {
        mine.setHasSent(1);
        theirs.setHasSent(1);

        BusinessException error = assertThrows(BusinessException.class, () -> sendCard(ChatCardTypeEnum.NOTE));

        assertEquals("笔记和题单只能发给好友", error.getMessage());
        verify(shareService, never()).grant(any(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void aNoteSentToAFriendCanBeRead() {
        when(relationService.isFriend(ME, PEER)).thenReturn(true);

        sendCard(ChatCardTypeEnum.NOTE);

        verify(shareService).grant("note", 7L, ME, PEER);
    }

    @Test
    void cardsFollowTheBlockRules() {
        when(relationService.isFriend(ME, PEER)).thenReturn(true);
        when(relationService.hasBlocked(PEER, ME)).thenReturn(true);

        BusinessException error = assertThrows(BusinessException.class, () -> sendCard(ChatCardTypeEnum.NOTE));

        assertEquals("对方不接收你的消息", error.getMessage());
        verify(shareService, never()).grant(any(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void recallingTheLastNoteCardTakesBackAccess() {
        when(messageMapper.selectById(400L)).thenReturn(card(400L, "note", 7L));

        service.recallMessage(400L, me);

        verify(shareService).revoke("note", 7L, ME, PEER);
    }

    @Test
    void anotherCopyOfTheCardKeepsAccess() {
        when(messageMapper.selectById(400L)).thenReturn(card(400L, "note", 7L));
        when(messageMapper.exists(any())).thenReturn(true);

        service.recallMessage(400L, me);

        verify(shareService, never()).revoke(any(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void recalledCardsHideTheCard() {
        ChatMessage recalled = card(400L, "note", 7L);
        recalled.setRecalled(1);

        ChatMessageVO vo = ChatServiceImpl.toMessageVO(recalled);

        assertNull(vo.getCard());
        assertNull(vo.getCardType());
    }

    @Test
    void theSharedPanelOnlyTakesKnownTypes() {
        assertThrows(BusinessException.class, () -> service.listShared(CONVERSATION, "video", null, null, me));
    }

    private ChatMessageVO sendCard(ChatCardTypeEnum type) {
        when(conversationMapper.selectOne(any())).thenReturn(conversation(CONVERSATION, null));
        return service.sendCard(PEER, type, 7L, "{\"title\":\"两数之和\"}", "看看我这个",
                type.isGrantsAccess(), me);
    }

    private static ChatMessage card(long id, String cardType, long cardId) {
        ChatMessage message = message(id, ME, "");
        message.setType("card");
        message.setCardType(cardType);
        message.setCardId(cardId);
        message.setCardData("{\"title\":\"我的笔记\"}");
        return message;
    }

    // endregion

    // region OJ 表情、回应

    @Test
    void aStickerCannotBeTheFirstMessageToAStranger() {
        BusinessException error = assertThrows(BusinessException.class, () -> service.sendMessage(sticker("ac"), me));

        assertEquals("第一条消息只能是文字", error.getMessage());
    }

    @Test
    void stickersCanBeSentOnceWeAreTalking() {
        mine.setHasSent(1);
        theirs.setHasSent(1);

        ChatMessageVO sent = service.sendMessage(sticker("orz"), me);

        assertEquals("sticker", sent.getType());
        assertEquals("orz", sent.getContent());
        assertTrue(sent.getReactions().isEmpty());
    }

    @Test
    void unknownStickersAreRefused() {
        BusinessException error = assertThrows(BusinessException.class, () -> service.sendMessage(sticker("x"), me));

        assertEquals("没有这个表情", error.getMessage());
    }

    @Test
    void aReactionIsSavedAndBothSidesAreTold() {
        when(relationService.isFriend(ME, PEER)).thenReturn(true);
        when(messageMapper.selectById(400L)).thenReturn(message(400L, PEER, "AC 了"));
        when(reactionMapper.selectList(any())).thenReturn(List.of(reaction(400L, ME, "👍")));

        List<ChatReactionVO> reactions = service.react(400L, "👍", me);

        ArgumentCaptor<ChatReaction> saved = ArgumentCaptor.forClass(ChatReaction.class);
        verify(reactionMapper).insert(saved.capture());
        assertEquals("👍", saved.getValue().getEmoji());
        assertEquals(CONVERSATION, saved.getValue().getConversationId());
        assertEquals(List.of(new ChatReactionVO(ME, "👍")), reactions);
        verify(realtimeHub).publish(eq(List.of(ME, PEER)), eq(RealtimeEvents.REACTION), any());
    }

    @Test
    void anotherEmojiReplacesMyReactionAndTheSameOneChangesNothing() {
        when(relationService.isFriend(ME, PEER)).thenReturn(true);
        when(messageMapper.selectById(400L)).thenReturn(message(400L, PEER, "AC 了"));
        ChatReaction existing = reaction(400L, ME, "👍");
        existing.setId(9L);
        when(reactionMapper.selectOne(any())).thenReturn(existing);

        service.react(400L, "👍", me);
        verify(realtimeHub, never()).publish(any(), eq(RealtimeEvents.REACTION), any());

        service.react(400L, "❤️", me);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<ChatReaction>> update = ArgumentCaptor.forClass(Wrapper.class);
        verify(reactionMapper).update(any(), update.capture());
        assertEquals("❤️", WrapperConditions.sets(update.getValue()).get("emoji"));
        verify(reactionMapper, never()).insert(any(ChatReaction.class));
    }

    @Test
    void strangersReactOnlyOnceWeAreTalking() {
        theirs.setHasSent(1);
        when(messageMapper.selectById(400L)).thenReturn(message(400L, PEER, "你好"));

        BusinessException error = assertThrows(BusinessException.class, () -> service.react(400L, "👍", me));

        assertEquals("聊起来之后才能回应", error.getMessage());
    }

    @Test
    void onlyEmojiCanBeAReaction() {
        when(relationService.isFriend(ME, PEER)).thenReturn(true);
        when(messageMapper.selectById(400L)).thenReturn(message(400L, PEER, "你好"));

        BusinessException error = assertThrows(BusinessException.class, () -> service.react(400L, "好", me));

        assertEquals("只能用表情回应", error.getMessage());
    }

    @Test
    void myReactionCanAlwaysBeTakenBack() {
        when(relationService.hasBlocked(ME, PEER)).thenReturn(true);
        when(messageMapper.selectById(400L)).thenReturn(message(400L, PEER, "你好"));
        when(reactionMapper.delete(any())).thenReturn(1);

        service.react(400L, null, me);

        verify(reactionMapper).delete(any());
        verify(realtimeHub).publish(eq(List.of(ME, PEER)), eq(RealtimeEvents.REACTION), any());
    }

    @Test
    void recalledAndSystemMessagesTakeNoReactions() {
        ChatMessage recalled = message(400L, PEER, "");
        recalled.setRecalled(1);
        when(messageMapper.selectById(400L)).thenReturn(recalled);

        BusinessException error = assertThrows(BusinessException.class, () -> service.react(400L, "👍", me));

        assertEquals("这条消息不能回应", error.getMessage());
    }

    // endregion

    // region 举报带来的限制

    @Test
    void aMutedUserCannotSendAnything() {
        when(relationService.isFriend(ME, PEER)).thenReturn(true);
        me.setChatBanUntil(new Date(System.currentTimeMillis() + 60_000));

        BusinessException error = assertThrows(BusinessException.class, () -> service.sendMessage(send("hi"), me));

        assertTrue(error.getMessage().startsWith("你被禁止私信到 "));
        verify(messageMapper, never()).insert(any(ChatMessage.class));
    }

    @Test
    void aFinishedMuteNoLongerCounts() {
        when(relationService.isFriend(ME, PEER)).thenReturn(true);
        me.setChatBanUntil(new Date(System.currentTimeMillis() - 60_000));

        assertEquals(500L, service.sendMessage(send("hi"), me).getId());
    }

    @Test
    void aPausedUserStillTalksToFriendsButNotStrangers() {
        when(restrictions.isPaused(ME)).thenReturn(true);

        BusinessException error = assertThrows(BusinessException.class, () -> service.sendMessage(send("hi"), me));
        assertEquals(ChatRestrictions.PAUSED, error.getMessage());

        when(relationService.isFriend(ME, PEER)).thenReturn(true);
        assertEquals(500L, service.sendMessage(send("hi"), me).getId());
    }

    @Test
    void removingAReportedMessageTellsBothSides() {
        when(messageMapper.selectById(400L)).thenReturn(message(400L, PEER, "广告"));
        when(conversationMapper.selectById(CONVERSATION)).thenReturn(conversation(CONVERSATION, 400L));

        assertTrue(service.removeMessage(400L));

        Map<String, Object> sets = WrapperConditions.sets(messageUpdate());
        assertEquals(1, sets.get("recalled"));
        assertEquals(1, sets.get("removed"));
        assertEquals("", sets.get("content"));
        verify(reactionMapper).delete(any());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> event = ArgumentCaptor.forClass(Map.class);
        verify(realtimeHub).publish(eq(List.of(ME, PEER)), eq(RealtimeEvents.RECALL), event.capture());
        assertEquals(true, event.getValue().get("removed"));
    }

    @Test
    void removedMessagesSaySo() {
        ChatMessage removed = message(400L, PEER, "");
        removed.setRecalled(1);
        removed.setRemoved(1);

        ChatMessageVO vo = ChatServiceImpl.toMessageVO(removed);

        assertTrue(vo.getRemoved());
        assertNull(vo.getContent());
    }

    @Test
    void unreadTellsMeAboutMyRestrictions() {
        me.setChatBanUntil(new Date(System.currentTimeMillis() + 60_000));
        when(restrictions.isPaused(ME)).thenReturn(true);

        ChatUnreadVO unread = service.getUnread(me);

        assertNotNull(unread.getMutedUntil());
        assertTrue(unread.getPaused());
    }

    // endregion

    // region 图片

    @Test
    void anImageCannotBeTheFirstMessageToAStranger() {
        when(chatImages.requireOwnImage(IMAGE_URL, ME)).thenReturn(chatImage());

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.sendMessage(imageRequest(IMAGE_URL), me));

        assertEquals("第一条消息只能是文字", error.getMessage());
        verify(chatImages, never()).attach(anyLong(), anyLong());
    }

    @Test
    void imagesCanBeSentOnceWeAreTalking() {
        mine.setHasSent(1);
        theirs.setHasSent(1);
        when(chatImages.requireOwnImage(IMAGE_URL, ME)).thenReturn(chatImage());

        ChatMessageVO sent = service.sendMessage(imageRequest(IMAGE_URL), me);

        assertEquals("image", sent.getType());
        assertNull(sent.getContent());
        assertEquals(IMAGE_URL, sent.getImage().getUrl());
        assertEquals(1600, sent.getImage().getWidth());
        assertEquals(900, sent.getImage().getHeight());
        assertFalse(sent.getImage().getExpired());
        verify(chatImages).attach(20L, 500L);
        verify(realtimeHub).publish(eq(List.of(ME, PEER)), eq(RealtimeEvents.MESSAGE), any());
    }

    @Test
    void onlyMyOwnChatImagesCanBeSent() {
        mine.setHasSent(1);
        theirs.setHasSent(1);
        when(chatImages.requireOwnImage(IMAGE_URL, ME))
                .thenThrow(new BusinessException(ErrorCode.PARAMS_ERROR, "图片无效"));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.sendMessage(imageRequest(IMAGE_URL), me));

        assertEquals("图片无效", error.getMessage());
        verify(messageMapper, never()).insert(any(ChatMessage.class));
    }

    @Test
    void anImageAndAStickerAtOnceAreRefused() {
        ChatSendRequest both = imageRequest(IMAGE_URL);
        both.setSticker("ac");

        assertThrows(BusinessException.class, () -> service.sendMessage(both, me));
        verify(messageMapper, never()).insert(any(ChatMessage.class));
    }

    @Test
    void recallingOrRemovingAnImageStopsUsingIt() {
        when(messageMapper.selectById(400L)).thenReturn(imageMessage(400L, ME, new Date()));
        assertTrue(service.recallMessage(400L, me));
        verify(chatImages).detach(400L);

        when(messageMapper.selectById(401L)).thenReturn(imageMessage(401L, PEER, new Date()));
        when(conversationMapper.selectById(CONVERSATION)).thenReturn(conversation(CONVERSATION, 401L));
        assertTrue(service.removeMessage(401L));
        verify(chatImages).detach(401L);
    }

    @Test
    void recallingTextHasNoImageToDrop() {
        when(messageMapper.selectById(400L)).thenReturn(message(400L, ME, "发错了"));

        service.recallMessage(400L, me);

        verify(chatImages, never()).detach(anyLong());
    }

    @Test
    void expiredImagesComeWithoutAnAddress() {
        Date longAgo = new Date(System.currentTimeMillis() - 31L * 24 * 3600 * 1000);
        ChatMessage old = imageMessage(400L, PEER, longAgo);
        ChatMessage fresh = imageMessage(401L, PEER, new Date());
        when(messageMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(fresh, old)));
        when(chatImages.isExpired(longAgo)).thenReturn(true);

        List<ChatMessageVO> list = service.listMessages(CONVERSATION, null, null, null, me);

        assertEquals(List.of(400L, 401L), list.stream().map(ChatMessageVO::getId).toList());
        assertTrue(list.get(0).getImage().getExpired());
        assertNull(list.get(0).getImage().getUrl());
        assertEquals(1600, list.get(0).getImage().getWidth());
        assertFalse(list.get(1).getImage().getExpired());
        assertEquals(IMAGE_URL, list.get(1).getImage().getUrl());
    }

    @Test
    void recalledImagesShowNothing() {
        ChatMessage recalled = imageMessage(400L, ME, new Date());
        recalled.setRecalled(1);
        recalled.setContent("");

        ChatMessageVO vo = ChatServiceImpl.toMessageVO(recalled);

        assertNull(vo.getImage());
        assertNull(vo.getContent());
    }

    // endregion

    // region 撤回、已读

    @Test
    void aFreshMessageCanBeRecalled() {
        when(messageMapper.selectById(400L)).thenReturn(message(400L, ME, "发错了"));

        assertTrue(service.recallMessage(400L, me));

        Wrapper<ChatMessage> update = messageUpdate();
        assertEquals(1, WrapperConditions.sets(update).get("recalled"));
        assertEquals("", WrapperConditions.sets(update).get("content"));
        verify(realtimeHub).publish(eq(List.of(ME, PEER)), eq(RealtimeEvents.RECALL), any());
    }

    @Test
    void anOldMessageCannotBeRecalled() {
        ChatMessage old = message(400L, ME, "很久以前");
        old.setCreateTime(new Date(System.currentTimeMillis() - 3 * 60_000));
        when(messageMapper.selectById(400L)).thenReturn(old);

        BusinessException error = assertThrows(BusinessException.class, () -> service.recallMessage(400L, me));

        assertEquals("超过 2 分钟，不能撤回", error.getMessage());
    }

    @Test
    void someoneElsesMessageCannotBeRecalled() {
        when(messageMapper.selectById(400L)).thenReturn(message(400L, PEER, "他的"));

        assertThrows(BusinessException.class, () -> service.recallMessage(400L, me));
    }

    @Test
    void recalledMessagesHideTheirText() {
        ChatMessage recalled = message(400L, ME, "");
        recalled.setRecalled(1);

        ChatMessageVO vo = ChatServiceImpl.toMessageVO(recalled);

        assertTrue(vo.getRecalled());
        assertNull(vo.getContent());
    }

    @Test
    void readingMovesForwardAndTellsMyOtherTabs() {
        mine.setLastReadId(300L);
        when(memberMapper.update(any(), any())).thenReturn(1);

        service.markRead(CONVERSATION, 200L, me);
        verify(realtimeHub, never()).publish(any(), eq(RealtimeEvents.READ), any());

        service.markRead(CONVERSATION, 400L, me);
        verify(realtimeHub).publish(eq(List.of(ME)), eq(RealtimeEvents.READ), any());
    }

    // endregion

    // region 会话

    @Test
    void deletingAConversationHidesItsHistoryForMeOnly() {
        ChatConversation conversation = conversation(CONVERSATION, 450L);
        when(conversationMapper.selectById(CONVERSATION)).thenReturn(conversation);

        service.deleteConversation(CONVERSATION, me);

        Map<String, Object> set = memberUpdate(100L);
        assertEquals(1, set.get("hidden"));
        assertEquals(450L, set.get("clearedId"));
        assertEquals(450L, set.get("lastReadId"));
    }

    @Test
    void openingAChatKeepsItHiddenFromThePeerUntilAMessage() {
        members.clear();
        when(conversationMapper.insert(any(ChatConversation.class))).thenAnswer(call -> {
            ((ChatConversation) call.getArgument(0)).setId(CONVERSATION);
            return 1;
        });
        List<ChatMember> inserted = new ArrayList<>();
        when(memberMapper.insert(any(ChatMember.class))).thenAnswer(call -> {
            inserted.add(call.getArgument(0));
            return 1;
        });
        when(conversationMapper.selectByIds(anyCollection())).thenReturn(List.of(conversation(CONVERSATION, null)));
        when(userService.listByIds(anyCollection())).thenReturn(List.of(peer));

        String state = service.openConversation(PEER, me).getState();

        assertEquals("new", state);
        assertEquals(2, inserted.size());
        assertEquals(0, inserted.get(0).getHidden());
        assertEquals(1, inserted.get(1).getHidden());
        assertEquals(PEER, inserted.get(1).getUserId());
    }

    @Test
    void unreadCountsFriendsAndKeepsMutedAndStrangersQuiet() {
        ChatMember friendChat = member(101L, 11L, ME, 3L);
        ChatMember mutedChat = member(102L, 12L, ME, 4L);
        mutedChat.setMuted(1);
        ChatMember strangerChat = member(103L, 13L, ME, 5L);
        ChatMember strangerSide = member(203L, 13L, 5L, ME);
        strangerSide.setHasSent(1);
        when(memberMapper.selectList(any())).thenAnswer(call -> {
            Map<String, Object> eqs = WrapperConditions.eqs(call.getArgument(0));
            return eqs.containsKey("hidden") ? List.of(friendChat, mutedChat, strangerChat) : List.of(strangerSide);
        });
        when(conversationMapper.selectList(any())).thenReturn(List.of(
                conversation(11L, 900L), conversation(12L, 901L), conversation(13L, 902L)));
        when(userService.listByIds(anyCollection())).thenReturn(List.of(user(3L), user(4L), user(5L)));
        Map<Long, Friendship> friends = new HashMap<>();
        friends.put(3L, new Friendship());
        friends.put(4L, new Friendship());
        when(relationService.friendships(eq(ME), anyCollection())).thenReturn(friends);
        when(messageMapper.selectUnreadCounts(anyLong(), anyCollection())).thenReturn(List.of(
                unread(11L, 3), unread(12L, 2), unread(13L, 1)));
        when(relationService.countPendingTo(ME)).thenReturn(2L);
        when(notificationService.countUnread(ME)).thenReturn(4);

        ChatUnreadVO unread = service.getUnread(me);

        assertEquals(3, unread.getMessages());
        assertTrue(unread.getQuiet());
        assertEquals(1, unread.getStrangers());
        assertEquals(2, unread.getFriendRequests());
        assertEquals(4, unread.getNotifications());
    }

    @Test
    void unreadCountsOnlyConversationsWithSomethingAfterWhereIRead() {
        ChatMember read = member(101L, 11L, ME, 3L);
        read.setLastReadId(900L);
        ChatMember cleared = member(102L, 12L, ME, 4L);
        cleared.setLastReadId(100L);
        cleared.setClearedId(901L);
        ChatMember fresh = member(103L, 13L, ME, 5L);
        fresh.setLastReadId(700L);
        fresh.setClearedId(800L);
        fresh.setHasSent(1);
        ChatMember empty = member(104L, 14L, ME, 6L);
        when(memberMapper.selectList(any())).thenReturn(List.of(read, cleared, fresh, empty));
        when(conversationMapper.selectList(any())).thenReturn(List.of(
                conversation(11L, 900L), conversation(12L, 901L), conversation(13L, 950L), conversation(14L, null)));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<UnreadRange>> ranges = ArgumentCaptor.forClass(Collection.class);
        when(messageMapper.selectUnreadCounts(eq(ME), ranges.capture())).thenReturn(List.of(unread(13L, 2)));

        ChatUnreadVO unread = service.getUnread(me);

        // 只数最后一条在我读到、删除到的位置之后的会话，从两个位置里靠后的那个往后数
        assertEquals(List.of(new UnreadRange(13L, 800L)), List.copyOf(ranges.getValue()));
        assertEquals(2, unread.getMessages());
        assertFalse(unread.getQuiet());
        // 我在这个会话里发过消息，不可能是陌生人的请求，不用查对方
        verify(userService, never()).listByIds(anyCollection());
    }

    @Test
    void unreadDoesNotCountWhenNothingIsNew() {
        ChatMember read = member(101L, 11L, ME, 3L);
        read.setLastReadId(900L);
        when(memberMapper.selectList(any())).thenReturn(List.of(read));
        when(conversationMapper.selectList(any())).thenReturn(List.of(conversation(11L, 900L)));

        ChatUnreadVO unread = service.getUnread(me);

        assertEquals(0, unread.getMessages());
        verify(messageMapper, never()).selectUnreadCounts(anyLong(), anyCollection());
        verify(conversationMapper, never()).selectByIds(anyCollection());
    }

    @Test
    void markingDoneRemembersTheLastMessageAndReadsIt() {
        when(conversationMapper.selectById(CONVERSATION)).thenReturn(conversation(CONVERSATION, 450L));

        service.updateConversation(done(true), me);

        Map<String, Object> set = memberUpdate(100L);
        assertEquals(450L, set.get("doneId"));
        assertEquals(450L, set.get("lastReadId"));
        assertFalse(set.containsKey("pinned"));
        verify(realtimeHub).publish(eq(List.of(ME)), eq(RealtimeEvents.CONVERSATION), any());
    }

    @Test
    void anEmptyConversationCanBeDoneAndMovedBack() {
        when(conversationMapper.selectById(CONVERSATION)).thenReturn(conversation(CONVERSATION, null));

        service.updateConversation(done(true), me);
        assertEquals(1L, memberUpdate(100L).get("doneId"));

        service.updateConversation(done(false), me);
        assertEquals(0, memberUpdate(100L).get("doneId"));
    }

    @Test
    void aDoneConversationComesBackWithANewMessage() {
        mine.setDoneId(450L);
        assertTrue(ChatServiceImpl.isDone(mine, conversation(CONVERSATION, 450L)));
        assertFalse(ChatServiceImpl.isDone(mine, conversation(CONVERSATION, 451L)));
        mine.setDoneId(0L);
        assertFalse(ChatServiceImpl.isDone(mine, conversation(CONVERSATION, 450L)));
        mine.setDoneId(null);
        assertFalse(ChatServiceImpl.isDone(mine, conversation(CONVERSATION, null)));
    }

    @Test
    void openingADoneChatBringsItBack() {
        mine.setDoneId(450L);
        when(conversationMapper.selectOne(any())).thenReturn(conversation(CONVERSATION, 450L));
        when(conversationMapper.selectByIds(anyCollection())).thenReturn(List.of(conversation(CONVERSATION, 450L)));
        when(userService.listByIds(anyCollection())).thenReturn(List.of(peer));

        ConversationVO opened = service.openConversation(PEER, me);

        assertEquals(0, memberUpdate(100L).get("doneId"));
        assertFalse(opened.getDone());
    }

    // endregion

    private Map<String, Object> memberUpdate(long memberId) {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<ChatMember>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(memberMapper, org.mockito.Mockito.atLeastOnce()).update(any(), captor.capture());
        Map<String, Object> merged = new HashMap<>();
        for (Wrapper<ChatMember> wrapper : captor.getAllValues()) {
            if (Objects.equals(WrapperConditions.eqs(wrapper).get("id"), memberId)) {
                merged.putAll(WrapperConditions.sets(wrapper));
            }
        }
        return merged;
    }

    private Wrapper<ChatMessage> messageUpdate() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<ChatMessage>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(messageMapper).update(any(), captor.capture());
        return captor.getValue();
    }

    private ChatMember findMember(Wrapper<?> wrapper) {
        Map<String, Object> eqs = WrapperConditions.eqs(wrapper);
        return members.stream()
                .filter(m -> Objects.equals(m.getConversationId(), eqs.get("conversationId"))
                        && Objects.equals(m.getUserId(), eqs.get("userId")))
                .findFirst()
                .orElse(null);
    }

    private static ChatConversationUpdateRequest done(boolean done) {
        ChatConversationUpdateRequest request = new ChatConversationUpdateRequest();
        request.setConversationId(CONVERSATION);
        request.setDone(done);
        return request;
    }

    private static ChatSendRequest send(String content) {
        ChatSendRequest request = new ChatSendRequest();
        request.setConversationId(CONVERSATION);
        request.setContent(content);
        return request;
    }

    private static ChatSendRequest imageRequest(String url) {
        ChatSendRequest request = new ChatSendRequest();
        request.setConversationId(CONVERSATION);
        request.setImage(url);
        return request;
    }

    private static Image chatImage() {
        Image image = new Image();
        image.setId(20L);
        image.setUserId(ME);
        image.setPurpose("chat");
        image.setObjectKey(IMAGE_URL.substring(5));
        image.setWidth(1600);
        image.setHeight(900);
        return image;
    }

    private static ChatMessage imageMessage(long id, long senderId, Date sentTime) {
        ChatMessage message = message(id, senderId, ChatImages.content(chatImage()));
        message.setType("image");
        message.setCreateTime(sentTime);
        return message;
    }

    private static ChatSendRequest sticker(String key) {
        ChatSendRequest request = new ChatSendRequest();
        request.setConversationId(CONVERSATION);
        request.setSticker(key);
        return request;
    }

    private static ChatReaction reaction(long messageId, long userId, String emoji) {
        ChatReaction reaction = new ChatReaction();
        reaction.setConversationId(CONVERSATION);
        reaction.setMessageId(messageId);
        reaction.setUserId(userId);
        reaction.setEmoji(emoji);
        return reaction;
    }

    private static ChatMember member(long id, long conversationId, long userId, long peerId) {
        ChatMember member = new ChatMember();
        member.setId(id);
        member.setConversationId(conversationId);
        member.setUserId(userId);
        member.setPeerId(peerId);
        member.setLastReadId(0L);
        member.setClearedId(0L);
        member.setHidden(0);
        member.setPinned(0);
        member.setMuted(0);
        member.setHasSent(0);
        return member;
    }

    private static ChatConversation conversation(long id, Long lastMessageId) {
        ChatConversation conversation = new ChatConversation();
        conversation.setId(id);
        conversation.setUserLow(ME);
        conversation.setUserHigh(PEER);
        conversation.setLastMessageId(lastMessageId);
        conversation.setCreateTime(new Date());
        return conversation;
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

    private static ConversationUnreadRow unread(long conversationId, long count) {
        ConversationUnreadRow row = new ConversationUnreadRow();
        row.setConversationId(conversationId);
        row.setUnread(count);
        return row;
    }

    private static User user(long id) {
        User user = new User();
        user.setId(id);
        user.setUserName("用户" + id);
        user.setUserRole("user");
        user.setMessagePermission("all");
        return user;
    }
}
