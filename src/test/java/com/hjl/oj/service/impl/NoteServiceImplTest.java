package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.model.dto.note.NoteAddRequest;
import com.hjl.oj.model.dto.note.NoteQueryRequest;
import com.hjl.oj.model.dto.note.NoteUpdateRequest;
import com.hjl.oj.model.entity.ContentShare;
import com.hjl.oj.model.entity.Friendship;
import com.hjl.oj.model.entity.Note;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ImagePurposeEnum;
import com.hjl.oj.model.vo.NoteOverviewVO;
import com.hjl.oj.model.vo.NoteSummaryVO;
import com.hjl.oj.model.vo.NoteTagVO;
import com.hjl.oj.model.vo.NoteVO;
import com.hjl.oj.service.ContentShareService;
import com.hjl.oj.service.ImageRefService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.RelationService;
import com.hjl.oj.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NoteServiceImplTest {

    private final QuestionService questionService = mock(QuestionService.class);

    private final ImageRefService imageRefService = mock(ImageRefService.class);

    private final ContentShareService shareService = mock(ContentShareService.class);

    private final RelationService relationService = mock(RelationService.class);

    private final UserService userService = mock(UserService.class);

    private NoteServiceImpl service;

    private final User me = user(1L);

    @BeforeEach
    void setUp() {
        service = spy(new NoteServiceImpl());
        ReflectionTestUtils.setField(service, "questionService", questionService);
        ReflectionTestUtils.setField(service, "imageRefService", imageRefService);
        ReflectionTestUtils.setField(service, "contentShareService", shareService);
        ReflectionTestUtils.setField(service, "relationService", relationService);
        ReflectionTestUtils.setField(service, "userService", userService);
        doReturn(0L).when(service).count(any(Wrapper.class));
        doReturn(List.of()).when(service).list(any(Wrapper.class));
        when(questionService.list(any(Wrapper.class))).thenReturn(List.of());
    }

    @Test
    void notesOnAQuestionAreNamedAfterIt() {
        when(questionService.getVisibleQuestion(5L, me)).thenReturn(question(5L, "两数之和"));
        ArgumentCaptor<Note> saved = captureSave();
        NoteAddRequest request = new NoteAddRequest();
        request.setQuestionId(5L);

        service.addNote(request, me);

        assertEquals("两数之和 笔记", saved.getValue().getTitle());
        assertEquals(5L, saved.getValue().getQuestionId());
        assertEquals("", saved.getValue().getContent());
        assertEquals(0, saved.getValue().getVersion());
    }

    @Test
    void freeNotesWithoutATitleAreUntitled() {
        ArgumentCaptor<Note> saved = captureSave();
        NoteAddRequest request = new NoteAddRequest();
        request.setTitle("   ");
        request.setContent("随手记");

        service.addNote(request, me);

        assertEquals("未命名笔记", saved.getValue().getTitle());
        assertNull(saved.getValue().getQuestionId());
        assertEquals("随手记", saved.getValue().getContent());
    }

    @Test
    void notesOnMissingQuestionsAreRejected() {
        when(questionService.getVisibleQuestion(5L, me))
                .thenThrow(new BusinessException(ErrorCode.NOT_FOUND_ERROR, "题目不存在"));
        NoteAddRequest request = new NoteAddRequest();
        request.setQuestionId(5L);

        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(),
                assertThrows(BusinessException.class, () -> service.addNote(request, me)).getCode());
        verify(service, never()).save(any(Note.class));
    }

    @Test
    void sizeLimitsAreChecked() {
        NoteAddRequest tooLong = new NoteAddRequest();
        tooLong.setContent("字".repeat(100_001));
        assertEquals(ErrorCode.PARAMS_ERROR.getCode(),
                assertThrows(BusinessException.class, () -> service.addNote(tooLong, me)).getCode());

        NoteAddRequest longTitle = new NoteAddRequest();
        longTitle.setTitle("题".repeat(81));
        assertEquals(ErrorCode.PARAMS_ERROR.getCode(),
                assertThrows(BusinessException.class, () -> service.addNote(longTitle, me)).getCode());

        doReturn(2000L).when(service).count(any(Wrapper.class));
        assertEquals(ErrorCode.OPERATION_ERROR.getCode(),
                assertThrows(BusinessException.class, () -> service.addNote(new NoteAddRequest(), me)).getCode());
    }

    @Test
    void savingWithAnOldVersionIsAConflict() {
        doReturn(false).when(service).update(any(Wrapper.class));
        doReturn(note(9L, 1L)).when(service).getById(9L);

        assertEquals(ErrorCode.CONFLICT_ERROR.getCode(),
                assertThrows(BusinessException.class, () -> service.updateNote(update(9L, 3), me)).getCode());
    }

    @Test
    void otherPeoplesNotesLookLikeTheyDoNotExist() {
        doReturn(false).when(service).update(any(Wrapper.class));
        doReturn(note(9L, 2L)).when(service).getById(9L);

        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(),
                assertThrows(BusinessException.class, () -> service.updateNote(update(9L, 3), me)).getCode());
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(),
                assertThrows(BusinessException.class, () -> service.getNote(9L, me)).getCode());
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(),
                assertThrows(BusinessException.class, () -> service.deleteNote(9L, me)).getCode());
    }

    @Test
    void savingChecksTheVersionAndBumpsIt() {
        doReturn(true).when(service).update(any(Wrapper.class));
        doReturn(note(9L, 1L)).when(service).getById(9L);
        NoteUpdateRequest request = update(9L, 3);
        request.setTitle("  ");

        service.updateNote(request, me);

        ArgumentCaptor<UpdateWrapper<Note>> captor = ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(service).update(captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertTrue(sqlSet.contains("version = version + 1"), sqlSet);
        // 条件里的参数要等生成 SQL 时才登记，先生成一次
        String where = captor.getValue().getSqlSegment();
        assertTrue(where.contains("version") && where.contains("userId"), where);
        assertTrue(captor.getValue().getParamNameValuePairs().containsValue(3));
        assertTrue(captor.getValue().getParamNameValuePairs().containsValue("未命名笔记"));
    }

    @Test
    void overviewCountsLinkedFreeAndTags() {
        doReturn(List.of(
                Map.of("noteCount", 3L),
                Map.of("questionId", 5L, "noteCount", 2L),
                Map.of("questionId", 6L, "noteCount", 1L))).when(service).listMaps(any(Wrapper.class));
        Question five = question(5L, "爬楼梯");
        five.setTags("[\"easy\",\"动态规划\"]");
        Question six = question(6L, "打家劫舍");
        six.setTags("[\"medium\",\"动态规划\",\"数组\"]");
        when(questionService.list(any(Wrapper.class))).thenReturn(List.of(five, six));

        NoteOverviewVO overview = service.getMyOverview(me);

        assertEquals(6, overview.getTotal());
        assertEquals(3, overview.getFree());
        assertEquals(3, overview.getLinked());
        // 难度标签不算；动态规划下 2 + 1 篇
        assertEquals(List.of(new NoteTagVO("动态规划", 3), new NoteTagVO("数组", 1)), overview.getTags());
    }

    @Test
    @SuppressWarnings("unchecked")
    void notesCanBeFilteredByLinkedAndTag() {
        doReturn(new Page<Note>(1, 20, 0)).when(service).page(any(), any(Wrapper.class));
        NoteQueryRequest request = new NoteQueryRequest();
        request.setCurrent(1);
        request.setPageSize(20);
        request.setLinked(true);
        request.setTag(" 动态规划 ");

        service.listMyNotes(request, me);

        ArgumentCaptor<QueryWrapper<Note>> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(service).page(any(), captor.capture());
        String where = captor.getValue().getSqlSegment();
        assertTrue(where.contains("questionId IS NOT NULL") && where.contains("tags LIKE"), where);
        assertTrue(captor.getValue().getParamNameValuePairs().containsValue("%\"动态规划\"%"));

        request.setLinked(false);
        request.setTag(null);
        service.listMyNotes(request, me);
        verify(service, times(2)).page(any(), captor.capture());
        assertTrue(captor.getValue().getSqlSegment().contains("questionId IS NULL"));
    }

    @Test
    void likeWildcardsInKeywordsAreSearchedLiterally() {
        assertEquals("100\\%\\_a\\\\b", NoteServiceImpl.escapeLike("100%_a\\b"));
    }

    @Test
    void savedNotesRecordTheImagesTheyUse() {
        captureSave();
        NoteAddRequest add = new NoteAddRequest();
        add.setContent("![](/img/check/note/2026/12/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.png)");
        service.addNote(add, me);
        verify(imageRefService).syncRefs(ImagePurposeEnum.NOTE, 9L, add.getContent());

        doReturn(true).when(service).update(any(Wrapper.class));
        service.updateNote(update(9L, 0), me);
        verify(imageRefService).syncRefs(ImagePurposeEnum.NOTE, 9L, "正文");

        doReturn(true).when(service).removeById(9L);
        service.deleteNote(9L, me);
        verify(imageRefService).clearRefs(ImagePurposeEnum.NOTE, 9L);
        // 分享出去的也收回
        verify(shareService).removeResource("note", 9L);
    }

    // region 分享

    @Test
    void aNoteIsVisibleToItsAuthorAndToFriendsItWasSharedWith() {
        Note note = note(9L, 1L);
        User friend = user(2L);
        User stranger = user(3L);
        when(shareService.isSharedWith("note", 9L, 2L)).thenReturn(true);
        when(shareService.isSharedWith("note", 9L, 3L)).thenReturn(true);
        when(relationService.isFriend(1L, 2L)).thenReturn(true);

        assertTrue(service.isVisibleTo(note, me));
        assertTrue(service.isVisibleTo(note, friend));
        // 分享过、但已经不是好友了
        assertFalse(service.isVisibleTo(note, stranger));
        assertFalse(service.isVisibleTo(note, user(4L)));
        assertFalse(service.isVisibleTo(note, null));
        assertFalse(service.isVisibleTo(null, me));
    }

    @Test
    void aSharedNoteOpensReadOnlyWithItsAuthor() {
        doReturn(note(9L, 2L)).when(service).getById(9L);
        when(shareService.isSharedWith("note", 9L, 1L)).thenReturn(true);
        when(relationService.isFriend(2L, 1L)).thenReturn(true);
        User author = user(2L);
        author.setUserName("小明");
        when(userService.getById(2L)).thenReturn(author);

        NoteVO vo = service.getNote(9L, me);

        assertTrue(vo.getReadOnly());
        assertEquals(2L, vo.getOwnerId());
        assertEquals("小明", vo.getOwnerName());
        // 只读也不能改
        doReturn(false).when(service).update(any(Wrapper.class));
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(),
                assertThrows(BusinessException.class, () -> service.updateNote(update(9L, 4), me)).getCode());
    }

    @Test
    void myOwnNoteIsEditable() {
        doReturn(note(9L, 1L)).when(service).getById(9L);

        NoteVO vo = service.getNote(9L, me);

        assertFalse(vo.getReadOnly());
        assertNull(vo.getOwnerId());
    }

    @Test
    void sharedWithMeListsNotesFromFriendsOnly() {
        when(shareService.sharedTo("note", 1L)).thenReturn(List.of(share(21L, 2L), share(22L, 3L)));
        when(relationService.friendships(eq(1L), anyCollection())).thenReturn(Map.of(2L, new Friendship()));
        Note note = note(21L, 2L);
        note.setContent("# 思路\n双指针");
        doReturn(List.of(note)).when(service).list(any(Wrapper.class));
        User author = user(2L);
        author.setUserName("小明");
        when(userService.listByIds(anyCollection())).thenReturn(List.of(author));

        List<NoteSummaryVO> shared = service.listSharedWithMe(me);

        assertEquals(1, shared.size());
        assertEquals(21L, shared.get(0).getId());
        assertEquals("小明", shared.get(0).getOwnerName());
    }

    // endregion

    @Test
    @SuppressWarnings("unchecked")
    void imageChecksReadOnlyTheIdAndAuthor() {
        ArgumentCaptor<Wrapper<Note>> query = ArgumentCaptor.forClass(Wrapper.class);
        doReturn(note(7L, 1L)).when(service).getOne(query.capture());

        assertEquals(1L, service.getForVisibility(7L).getUserId());

        // 不读正文（最多 10 万字）
        assertEquals("id,userId", ((QueryWrapper<Note>) query.getValue()).getSqlSelect());
    }

    private ArgumentCaptor<Note> captureSave() {
        ArgumentCaptor<Note> captor = ArgumentCaptor.forClass(Note.class);
        // 保存时模拟数据库分配 id；之后按 id 读回来的就是刚保存的那篇
        doAnswer(invocation -> {
            invocation.<Note>getArgument(0).setId(9L);
            return true;
        }).when(service).save(captor.capture());
        doAnswer(invocation -> captor.getValue()).when(service).getById(9L);
        return captor;
    }

    private static NoteUpdateRequest update(long id, int version) {
        NoteUpdateRequest request = new NoteUpdateRequest();
        request.setId(id);
        request.setVersion(version);
        request.setTitle("思路");
        request.setContent("正文");
        return request;
    }

    private static Note note(long id, long userId) {
        Note note = new Note();
        note.setId(id);
        note.setUserId(userId);
        note.setTitle("笔记");
        note.setVersion(4);
        return note;
    }

    private static ContentShare share(long noteId, long ownerId) {
        ContentShare share = new ContentShare();
        share.setResourceType("note");
        share.setResourceId(noteId);
        share.setOwnerId(ownerId);
        share.setUserId(1L);
        return share;
    }

    private static Question question(long id, String title) {
        Question question = new Question();
        question.setId(id);
        question.setTitle(title);
        question.setTags("[\"easy\"]");
        return question;
    }

    private static User user(long id) {
        User user = new User();
        user.setId(id);
        return user;
    }
}
