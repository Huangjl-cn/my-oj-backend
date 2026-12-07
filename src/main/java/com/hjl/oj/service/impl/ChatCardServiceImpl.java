package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hjl.oj.chat.ChatCards;
import com.hjl.oj.model.entity.ChatMessage;
import com.hjl.oj.model.entity.Friendship;
import com.hjl.oj.model.entity.Note;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ChatCardTypeEnum;
import com.hjl.oj.model.enums.ChatMessageTypeEnum;
import com.hjl.oj.model.vo.ChatCardVO;
import com.hjl.oj.model.vo.QuestionListVO;
import com.hjl.oj.service.ChatCardService;
import com.hjl.oj.service.ContentShareService;
import com.hjl.oj.service.NoteService;
import com.hjl.oj.service.QuestionListService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.QuestionSubmitService;
import com.hjl.oj.service.RelationService;
import com.hjl.oj.utils.NoteSnippets;
import com.hjl.oj.utils.QuestionStats;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 卡片按看的人现算。题目、题解、提交、笔记都要用到的题目一次查出；看不了的卡片 available = false，标题留分享时的
 */
@Service
public class ChatCardServiceImpl implements ChatCardService {

    /**
     * 笔记卡片上的摘要多少字
     */
    static final int EXCERPT_LENGTH = 90;

    /**
     * 摘要只从正文开头这么多字里取，不把整篇读出来
     */
    private static final int EXCERPT_SOURCE_LENGTH = 400;

    @Resource
    private QuestionService questionService;

    @Resource
    private QuestionSubmitService questionSubmitService;

    @Resource
    private NoteService noteService;

    @Resource
    private QuestionListService questionListService;

    @Resource
    private ContentShareService contentShareService;

    @Resource
    private RelationService relationService;

    @Override
    public Map<Long, ChatCardVO> resolve(Collection<ChatMessage> messages, User viewer) {
        Map<Long, ChatCardVO> cards = new HashMap<>();
        Map<ChatCardTypeEnum, List<ChatMessage>> byType = new EnumMap<>(ChatCardTypeEnum.class);
        for (ChatMessage message : messages) {
            ChatCardTypeEnum type = ChatCardTypeEnum.of(message.getCardType());
            if (type == null || !ChatMessageTypeEnum.CARD.getValue().equals(message.getType())
                    || (message.getRecalled() != null && message.getRecalled() != 0)) {
                continue;
            }
            cards.put(message.getId(), ChatCards.fromMessage(message));
            byType.computeIfAbsent(type, key -> new ArrayList<>()).add(message);
        }
        if (cards.isEmpty()) {
            return cards;
        }
        List<ChatMessage> questionCards = new ArrayList<>(byType.getOrDefault(ChatCardTypeEnum.QUESTION, List.of()));
        questionCards.addAll(byType.getOrDefault(ChatCardTypeEnum.SOLUTION, List.of()));
        List<ChatMessage> submissionCards = byType.getOrDefault(ChatCardTypeEnum.SUBMISSION, List.of());
        List<ChatMessage> noteCards = byType.getOrDefault(ChatCardTypeEnum.NOTE, List.of());
        List<ChatMessage> listCards = byType.getOrDefault(ChatCardTypeEnum.LIST, List.of());

        Map<Long, QuestionSubmit> submissions = loadSubmissions(cardIds(submissionCards));
        Map<Long, Note> notes = loadNotes(cardIds(noteCards));
        Set<Long> questionIds = new HashSet<>(cardIds(questionCards));
        submissions.values().forEach(submission -> questionIds.add(submission.getQuestionId()));
        notes.values().stream().map(Note::getQuestionId).filter(Objects::nonNull).forEach(questionIds::add);
        Map<Long, Question> questions = loadQuestions(questionIds);

        fillQuestions(questionCards, questions, cards, viewer);
        fillSubmissions(submissionCards, submissions, questions, cards, viewer);
        fillNotes(noteCards, notes, questions, cards, viewer);
        fillLists(listCards, cards, viewer);
        return cards;
    }

    /**
     * 题目、题解：看的人和发的人各自的做题状态
     */
    private void fillQuestions(List<ChatMessage> messages, Map<Long, Question> questions,
                               Map<Long, ChatCardVO> cards, User viewer) {
        if (messages.isEmpty()) {
            return;
        }
        long me = viewer.getId();
        Map<Long, String> mine = questionSubmitService.questionStatuses(me, cardIds(messages));
        Map<Long, Map<Long, String>> senders = new HashMap<>();
        messages.stream()
                .filter(message -> !Objects.equals(message.getSenderId(), me))
                .collect(Collectors.groupingBy(ChatMessage::getSenderId))
                .forEach((senderId, sent) ->
                        senders.put(senderId, questionSubmitService.questionStatuses(senderId, cardIds(sent))));
        for (ChatMessage message : messages) {
            ChatCardVO card = cards.get(message.getId());
            Question question = message.getCardId() == null ? null : questions.get(message.getCardId());
            if (question == null || !questionService.isVisibleTo(question, viewer)) {
                card.setAvailable(false);
                continue;
            }
            card.setTitle(question.getTitle());
            card.setTags(QuestionStats.parseTags(question.getTags()));
            card.setSubmitNum(question.getSubmitNum());
            card.setAcceptedNum(question.getAcceptedNum());
            card.setViewerStatus(mine.get(question.getId()));
            card.setSenderStatus(Objects.equals(message.getSenderId(), me) ? mine.get(question.getId())
                    : senders.getOrDefault(message.getSenderId(), Map.of()).get(question.getId()));
        }
    }

    /**
     * 提交：结果、用时等用分享时的快照，这里只看提交和题目还在不在、看不看得到
     */
    private void fillSubmissions(List<ChatMessage> messages, Map<Long, QuestionSubmit> submissions,
                                 Map<Long, Question> questions, Map<Long, ChatCardVO> cards, User viewer) {
        for (ChatMessage message : messages) {
            ChatCardVO card = cards.get(message.getId());
            QuestionSubmit submission = message.getCardId() == null ? null : submissions.get(message.getCardId());
            Question question = submission == null ? null : questions.get(submission.getQuestionId());
            if (question == null || !questionService.isVisibleTo(question, viewer)) {
                card.setAvailable(false);
                continue;
            }
            card.setQuestionId(question.getId());
            card.setQuestionTitle(question.getTitle());
        }
    }

    /**
     * 笔记：自己的，或者分享给了我而且还是好友的才能打开；能打开才给摘要
     */
    private void fillNotes(List<ChatMessage> messages, Map<Long, Note> notes, Map<Long, Question> questions,
                           Map<Long, ChatCardVO> cards, User viewer) {
        if (messages.isEmpty()) {
            return;
        }
        long me = viewer.getId();
        List<Note> others = notes.values().stream().filter(note -> !Objects.equals(note.getUserId(), me)).toList();
        Set<Long> shared = contentShareService.sharedWith(ChatCardTypeEnum.NOTE.getValue(),
                others.stream().map(Note::getId).toList(), me);
        Map<Long, Friendship> friends = relationService.friendships(me, others.stream()
                .filter(note -> shared.contains(note.getId())).map(Note::getUserId).distinct().toList());
        for (ChatMessage message : messages) {
            ChatCardVO card = cards.get(message.getId());
            Note note = message.getCardId() == null ? null : notes.get(message.getCardId());
            boolean readable = note != null && (Objects.equals(note.getUserId(), me)
                    || (shared.contains(note.getId()) && friends.containsKey(note.getUserId())));
            if (!readable) {
                card.setAvailable(false);
                continue;
            }
            card.setTitle(note.getTitle());
            card.setExcerpt(NoteSnippets.plain(note.getContent(), EXCERPT_LENGTH));
            card.setUpdateTime(note.getUpdateTime());
            card.setQuestionId(note.getQuestionId());
            Question question = note.getQuestionId() == null ? null : questions.get(note.getQuestionId());
            card.setQuestionTitle(question == null ? null : question.getTitle());
        }
    }

    /**
     * 题单：能看的（官方、自己的、好友分享给我的）给题数和我的进度
     */
    private void fillLists(List<ChatMessage> messages, Map<Long, ChatCardVO> cards, User viewer) {
        if (messages.isEmpty()) {
            return;
        }
        Map<Long, QuestionListVO> lists = questionListService.listReadableVOs(cardIds(messages), viewer);
        for (ChatMessage message : messages) {
            ChatCardVO card = cards.get(message.getId());
            QuestionListVO list = message.getCardId() == null ? null : lists.get(message.getCardId());
            if (list == null) {
                card.setAvailable(false);
                continue;
            }
            card.setTitle(list.getTitle());
            card.setListType(list.getType());
            card.setQuestionCount(list.getQuestionCount());
            card.setSolvedCount(list.getSolvedCount());
        }
    }

    private static List<Long> cardIds(List<ChatMessage> messages) {
        return messages.stream().map(ChatMessage::getCardId).filter(Objects::nonNull).distinct().toList();
    }

    private Map<Long, Question> loadQuestions(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return byId(questionService.list(new QueryWrapper<Question>()
                .select("id", "userId", "title", "tags", "submitNum", "acceptedNum", "reviewStatus")
                .in("id", ids)), Question::getId);
    }

    private Map<Long, QuestionSubmit> loadSubmissions(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return byId(questionSubmitService.list(new QueryWrapper<QuestionSubmit>()
                .select("id", "questionId", "userId")
                .in("id", ids)), QuestionSubmit::getId);
    }

    private Map<Long, Note> loadNotes(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return byId(noteService.list(new QueryWrapper<Note>()
                .select("id", "userId", "questionId", "title", "updateTime",
                        "LEFT(content, " + EXCERPT_SOURCE_LENGTH + ") AS content")
                .in("id", ids)), Note::getId);
    }

    private static <T> Map<Long, T> byId(List<T> rows, Function<T, Long> id) {
        return rows.stream().collect(Collectors.toMap(id, Function.identity(), (first, second) -> first));
    }
}
