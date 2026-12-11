package com.hjl.oj.chat;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.mapper.ChatConversationMapper;
import com.hjl.oj.mapper.ChatMessageMapper;
import com.hjl.oj.mapper.ChatReportMapper;
import com.hjl.oj.mapper.ImageMapper;
import com.hjl.oj.mapper.ImageRefMapper;
import com.hjl.oj.model.entity.ChatConversation;
import com.hjl.oj.model.entity.ChatMessage;
import com.hjl.oj.model.entity.Image;
import com.hjl.oj.model.entity.ImageRef;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.ChatImageVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatImagesTest {

    private static final String KEY = "check/chat/2026/12/0123456789abcdef0123456789abcdef.webp";

    private static final String URL = "/img/" + KEY;

    private static final long SENDER = 1L;

    private static final long PEER = 2L;

    private static final long MESSAGE = 500L;

    private final ImageMapper imageMapper = mock(ImageMapper.class);

    private final ImageRefMapper refMapper = mock(ImageRefMapper.class);

    private final ChatMessageMapper messageMapper = mock(ChatMessageMapper.class);

    private final ChatConversationMapper conversationMapper = mock(ChatConversationMapper.class);

    private final ChatReportMapper reportMapper = mock(ChatReportMapper.class);

    private final ChatProperties properties = new ChatProperties();

    private ChatImages images;

    @BeforeEach
    void setUp() {
        images = new ChatImages();
        ReflectionTestUtils.setField(images, "imageMapper", imageMapper);
        ReflectionTestUtils.setField(images, "imageRefMapper", refMapper);
        ReflectionTestUtils.setField(images, "messageMapper", messageMapper);
        ReflectionTestUtils.setField(images, "conversationMapper", conversationMapper);
        ReflectionTestUtils.setField(images, "reportMapper", reportMapper);
        ReflectionTestUtils.setField(images, "chatProperties", properties);
        ChatConversation conversation = new ChatConversation();
        conversation.setId(10L);
        conversation.setUserLow(SENDER);
        conversation.setUserHigh(PEER);
        when(conversationMapper.selectOne(any(Wrapper.class))).thenReturn(conversation);
    }

    @Test
    void theMessageKeepsTheAddressAndSize() {
        String content = ChatImages.content(image(SENDER, "chat"));

        ChatImageVO image = ChatImages.parse(content);

        assertEquals(URL, image.getUrl());
        assertEquals(1600, image.getWidth());
        assertEquals(900, image.getHeight());
        assertFalse(image.getExpired());
        assertNull(ChatImages.parse(""));
        assertNull(ChatImages.parse("不是 JSON"));
        assertNull(ChatImages.parse("{\"url\":\"https://example.com/a.png\"}"));
    }

    @Test
    void onlyMyOwnChatImagesCanBeSent() {
        when(imageMapper.selectOne(any(Wrapper.class))).thenReturn(image(SENDER, "chat"));
        assertEquals(KEY, images.requireOwnImage("https://myoj.space" + URL, SENDER).getObjectKey());

        assertRefused(() -> images.requireOwnImage(URL, PEER));
        when(imageMapper.selectOne(any(Wrapper.class))).thenReturn(image(SENDER, "note"));
        assertRefused(() -> images.requireOwnImage(URL, SENDER));
        when(imageMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        assertRefused(() -> images.requireOwnImage(URL, SENDER));
        assertRefused(() -> images.requireOwnImage("https://example.com/a.png", SENDER));
    }

    @Test
    void bothPeopleSeeItUntilItExpires() {
        when(messageMapper.selectOne(any(Wrapper.class))).thenReturn(message(daysAgo(29)));

        assertTrue(images.isVisibleTo(MESSAGE, SENDER, user(SENDER), false));
        assertTrue(images.isVisibleTo(MESSAGE, SENDER, user(PEER), false));
        assertFalse(images.isVisibleTo(MESSAGE, SENDER, user(3L), false));
        assertFalse(images.isVisibleTo(MESSAGE, SENDER, null, false));

        when(messageMapper.selectOne(any(Wrapper.class))).thenReturn(message(daysAgo(31)));
        assertFalse(images.isVisibleTo(MESSAGE, SENDER, user(PEER), false));
    }

    @Test
    void recalledOrCopiedImagesAreNotShown() {
        ChatMessage recalled = message(new Date());
        recalled.setRecalled(1);
        when(messageMapper.selectOne(any(Wrapper.class))).thenReturn(recalled);
        assertFalse(images.isVisibleTo(MESSAGE, SENDER, user(PEER), false));

        // 别人把我的图的地址发出去：不靠他那条消息给人看
        when(messageMapper.selectOne(any(Wrapper.class))).thenReturn(message(new Date()));
        assertFalse(images.isVisibleTo(MESSAGE, PEER, user(PEER), false));
    }

    @Test
    void adminsSeeImagesInReportedChatsOnly() {
        User admin = user(9L);
        when(messageMapper.selectOne(any(Wrapper.class))).thenReturn(message(daysAgo(40)));

        when(reportMapper.exists(any(Wrapper.class))).thenReturn(true);
        assertTrue(images.isVisibleTo(MESSAGE, SENDER, admin, true));
        assertFalse(images.isVisibleTo(MESSAGE, SENDER, user(3L), false));

        when(reportMapper.exists(any(Wrapper.class))).thenReturn(false);
        assertFalse(images.isVisibleTo(MESSAGE, SENDER, admin, true));
    }

    @Test
    void expiryFollowsTheRetentionDays() {
        assertFalse(images.isExpired(daysAgo(29)));
        assertTrue(images.isExpired(daysAgo(31)));
        properties.setImageRetentionDays(60);
        assertFalse(images.isExpired(daysAgo(31)));
        assertFalse(images.isExpired(null));
    }

    @Test
    void sendingRecordsTheImageAndRecallingDropsIt() {
        ArgumentCaptor<ImageRef> added = ArgumentCaptor.forClass(ImageRef.class);

        images.attach(20L, MESSAGE);
        images.detach(MESSAGE);

        verify(refMapper).insert(added.capture());
        assertEquals(20L, added.getValue().getImageId());
        assertEquals("chat", added.getValue().getRefType());
        assertEquals(MESSAGE, added.getValue().getRefId());
        verify(refMapper).delete(any(Wrapper.class));
    }

    @Test
    void expiredReferencesAreDroppedBatchByBatch() {
        List<Long> full = LongStream.range(0, ChatImages.EXPIRE_BATCH).boxed().toList();
        when(refMapper.selectExpiredChatRefIds(any(Date.class), anyInt())).thenReturn(full, List.of(5000L, 5001L));
        when(refMapper.deleteByIds(anyCollection())).thenAnswer(call -> ((Collection<?>) call.getArgument(0)).size());
        ArgumentCaptor<Date> before = ArgumentCaptor.forClass(Date.class);

        assertEquals(ChatImages.EXPIRE_BATCH + 2, images.expireRefs());

        verify(refMapper, times(2)).selectExpiredChatRefIds(before.capture(), anyInt());
        long age = System.currentTimeMillis() - before.getValue().getTime();
        assertTrue(Math.abs(age - Duration.ofDays(30).toMillis()) < 60_000, "按 30 天算");
    }

    @Test
    void nothingExpiredDeletesNothing() {
        when(refMapper.selectExpiredChatRefIds(any(Date.class), anyInt())).thenReturn(List.of());

        assertEquals(0, images.expireRefs());

        verify(refMapper, never()).deleteByIds(anyCollection());
    }

    private static void assertRefused(Runnable action) {
        BusinessException error = assertThrows(BusinessException.class, action::run);
        assertEquals("图片无效", error.getMessage());
    }

    private static Date daysAgo(int days) {
        return new Date(System.currentTimeMillis() - Duration.ofDays(days).toMillis());
    }

    private static Image image(long ownerId, String purpose) {
        Image image = new Image();
        image.setId(20L);
        image.setUserId(ownerId);
        image.setPurpose(purpose);
        image.setObjectKey(KEY);
        image.setWidth(1600);
        image.setHeight(900);
        return image;
    }

    private static ChatMessage message(Date sentTime) {
        ChatMessage message = new ChatMessage();
        message.setId(MESSAGE);
        message.setConversationId(10L);
        message.setSenderId(SENDER);
        message.setType("image");
        message.setContent(ChatImages.content(image(SENDER, "chat")));
        message.setRecalled(0);
        message.setCreateTime(sentTime);
        return message;
    }

    private static User user(long id) {
        User user = new User();
        user.setId(id);
        return user;
    }
}
