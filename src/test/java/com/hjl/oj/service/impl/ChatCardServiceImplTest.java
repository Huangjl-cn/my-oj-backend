package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.hjl.oj.model.entity.ChatMessage;
import com.hjl.oj.model.entity.Friendship;
import com.hjl.oj.model.entity.Note;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.ChatCardVO;
import com.hjl.oj.model.vo.QuestionListVO;
import com.hjl.oj.service.ContentShareService;
import com.hjl.oj.service.NoteService;
import com.hjl.oj.service.QuestionListService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.QuestionSubmitService;
import com.hjl.oj.service.RelationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ChatCardServiceImplTest {

    private static final long ME = 1L;

    private static final long PEER = 2L;

    private final QuestionService questionService = mock(QuestionService.class);

    private final QuestionSubmitService submitService = mock(QuestionSubmitService.class);

    private final NoteService noteService = mock(NoteService.class);

    private final QuestionListService listService = mock(QuestionListService.class);

    private final ContentShareService shareService = mock(ContentShareService.class);

    private final RelationService relationService = mock(RelationService.class);

    private final User me = new User();

    private ChatCardServiceImpl service;

    @BeforeEach
    void setUp() {
        me.setId(ME);
        service = new ChatCardServiceImpl();
        ReflectionTestUtils.setField(service, "questionService", questionService);
        ReflectionTestUtils.setField(service, "questionSubmitService", submitService);
        ReflectionTestUtils.setField(service, "noteService", noteService);
        ReflectionTestUtils.setField(service, "questionListService", listService);
        ReflectionTestUtils.setField(service, "contentShareService", shareService);
        ReflectionTestUtils.setField(service, "relationService", relationService);
        when(questionService.list(any(Wrapper.class))).thenReturn(List.of());
        when(questionService.isVisibleTo(any(), any())).thenReturn(true);
    }

    @Test
    void aQuestionCardShowsWhereEachOfUsIs() {
        when(questionService.list(any(Wrapper.class))).thenReturn(List.of(question(5L)));
        when(submitService.questionStatuses(eq(ME), anyCollection())).thenReturn(Map.of(5L, "failed"));
        when(submitService.questionStatuses(eq(PEER), anyCollection())).thenReturn(Map.of(5L, "passed"));

        ChatCardVO fromPeer = service.resolve(List.of(card(100L, PEER, "question", 5L)), me).get(100L);
        ChatCardVO fromMe = service.resolve(List.of(card(101L, ME, "question", 5L)), me).get(101L);

        assertTrue(fromPeer.getAvailable());
        assertEquals("两数之和（改名后）", fromPeer.getTitle());
        assertEquals("failed", fromPeer.getViewerStatus());
        assertEquals("passed", fromPeer.getSenderStatus());
        assertEquals(List.of("简单"), fromPeer.getTags());
        assertEquals("failed", fromMe.getSenderStatus());
    }

    @Test
    void aMissingQuestionKeepsItsOldTitle() {
        ChatCardVO card = service.resolve(List.of(card(100L, PEER, "solution", 5L)), me).get(100L);

        assertFalse(card.getAvailable());
        assertEquals("两数之和", card.getTitle());
    }

    @Test
    void aSubmissionCardChecksItIsStillThere() {
        QuestionSubmit submission = new QuestionSubmit();
        submission.setId(70L);
        submission.setQuestionId(5L);
        when(submitService.list(any(Wrapper.class))).thenReturn(List.of(submission));
        when(questionService.list(any(Wrapper.class))).thenReturn(List.of(question(5L)));

        Map<Long, ChatCardVO> cards = service.resolve(List.of(
                card(100L, PEER, "submission", 70L), card(101L, PEER, "submission", 71L)), me);

        assertTrue(cards.get(100L).getAvailable());
        assertEquals("两数之和（改名后）", cards.get(100L).getQuestionTitle());
        assertFalse(cards.get(101L).getAvailable());
    }

    @Test
    void aNoteOpensOnlyWhileItIsSharedWithAFriend() {
        Note note = new Note();
        note.setId(9L);
        note.setUserId(PEER);
        note.setTitle("双指针");
        note.setContent("## 思路\n左右两个指针往中间走");
        note.setUpdateTime(new Date());
        when(noteService.list(any(Wrapper.class))).thenReturn(List.of(note));
        when(shareService.sharedWith(eq("note"), anyCollection(), eq(ME))).thenReturn(Set.of(9L));
        when(relationService.friendships(eq(ME), anyCollection())).thenReturn(Map.of(PEER, new Friendship()));

        ChatCardVO open = service.resolve(List.of(card(100L, PEER, "note", 9L)), me).get(100L);

        assertTrue(open.getAvailable());
        assertEquals("思路 左右两个指针往中间走", open.getExcerpt());

        when(relationService.friendships(eq(ME), anyCollection())).thenReturn(Map.of());
        ChatCardVO closed = service.resolve(List.of(card(100L, PEER, "note", 9L)), me).get(100L);

        assertFalse(closed.getAvailable());
        assertNull(closed.getExcerpt());
    }

    @Test
    void aListCardShowsMyProgress() {
        QuestionListVO list = new QuestionListVO();
        list.setId(30L);
        list.setTitle("热题 100");
        list.setType("official");
        list.setQuestionCount(100);
        list.setSolvedCount(12);
        when(listService.listReadableVOs(anyCollection(), eq(me))).thenReturn(Map.of(30L, list));

        Map<Long, ChatCardVO> cards = service.resolve(List.of(
                card(100L, PEER, "list", 30L), card(101L, PEER, "list", 31L)), me);

        assertEquals(12, cards.get(100L).getSolvedCount());
        assertEquals("official", cards.get(100L).getListType());
        assertFalse(cards.get(101L).getAvailable());
    }

    @Test
    void statsCardsAreJustTheSnapshotAndOtherMessagesAreSkipped() {
        ChatMessage stats = card(100L, PEER, "stats", null);
        stats.setCardData("{\"title\":\"做题战绩\",\"solved\":12,\"weekDays\":[0,1,2,0,3,1,2]}");
        ChatMessage text = card(101L, PEER, null, null);
        text.setType("text");
        ChatMessage recalled = card(102L, PEER, "question", 5L);
        recalled.setRecalled(1);

        Map<Long, ChatCardVO> cards = service.resolve(List.of(stats, text, recalled), me);

        assertEquals(Set.of(100L), cards.keySet());
        assertEquals(12, cards.get(100L).getSolved());
        assertEquals(7, cards.get(100L).getWeekDays().size());
        verifyNoInteractions(submitService, noteService, listService, shareService, relationService);
    }

    private static ChatMessage card(long id, long senderId, String cardType, Long cardId) {
        ChatMessage message = new ChatMessage();
        message.setId(id);
        message.setConversationId(10L);
        message.setSenderId(senderId);
        message.setType("card");
        message.setContent("");
        message.setCardType(cardType);
        message.setCardId(cardId);
        message.setCardData("{\"title\":\"两数之和\"}");
        message.setRecalled(0);
        return message;
    }

    private static Question question(long id) {
        Question question = new Question();
        question.setId(id);
        question.setTitle("两数之和（改名后）");
        question.setTags("[\"简单\"]");
        question.setReviewStatus(1);
        return question;
    }
}
