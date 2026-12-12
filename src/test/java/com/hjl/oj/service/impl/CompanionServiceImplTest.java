package com.hjl.oj.service.impl;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.hjl.oj.ai.call.AiCallGuard;
import com.hjl.oj.ai.call.AiSyncCallLimiter;
import com.hjl.oj.ai.call.AiWorkers;
import com.hjl.oj.ai.config.AiMode;
import com.hjl.oj.ai.config.AiProperties;
import com.hjl.oj.ai.key.AiCredential;
import com.hjl.oj.ai.model.ThinkingEffort;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.companion.assistant.CompanionAssistantFactory;
import com.hjl.oj.companion.assistant.CompanionChatAssistant;
import com.hjl.oj.companion.assistant.CompanionHintAssistant;
import com.hjl.oj.companion.assistant.CompanionHintStreamAssistant;
import com.hjl.oj.companion.assistant.HintAnswer;
import com.hjl.oj.companion.assistant.HintEditAnswer;
import com.hjl.oj.companion.assistant.CompanionReactionAssistant;
import com.hjl.oj.companion.assistant.ReactionAnswer;
import com.hjl.oj.companion.memory.ConversationMemoryId;
import com.hjl.oj.companion.hint.HintLadder;
import com.hjl.oj.companion.memory.MemoryCompactor;
import com.hjl.oj.companion.memory.MysqlChatMemoryStore;
import com.hjl.oj.companion.memory.TurnMemory;
import com.hjl.oj.companion.memory.UserQuestions;
import com.hjl.oj.companion.prompt.CompanionPrompts;
import com.hjl.oj.companion.tool.CodeEditTools;
import com.hjl.oj.companion.tool.CodeRewriteTools;
import com.hjl.oj.companion.tool.LevelTools;
import com.hjl.oj.companion.tool.NoteTools;
import com.hjl.oj.companion.tool.SubmissionHistoryTools;
import com.hjl.oj.companion.trace.TraceRecorder;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.model.dto.companion.CodeQuote;
import com.hjl.oj.model.dto.companion.CodeSnapshot;
import com.hjl.oj.model.dto.companion.CompanionChatRequest;
import com.hjl.oj.model.dto.companion.CompanionCompactRequest;
import com.hjl.oj.model.dto.companion.CompanionDeleteConversationRequest;
import com.hjl.oj.model.dto.companion.CompanionHintRequest;
import com.hjl.oj.model.dto.companion.CompanionLevelRequest;
import com.hjl.oj.model.dto.companion.CompanionReactRequest;
import com.hjl.oj.model.entity.CompanionConversation;
import com.hjl.oj.model.entity.CompanionMessage;
import com.hjl.oj.model.entity.CompanionSession;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.CompanionMessageTypeEnum;
import com.hjl.oj.model.enums.CompanionMoodEnum;
import com.hjl.oj.model.enums.HintModeEnum;
import com.hjl.oj.model.enums.HintTrackEnum;
import com.hjl.oj.model.enums.QuestionSubmitStatusEnum;
import com.hjl.oj.model.vo.CompanionHintVO;
import com.hjl.oj.model.vo.CompanionReactionVO;
import com.hjl.oj.model.vo.CompanionSessionVO;
import com.hjl.oj.model.vo.HintStepVO;
import com.hjl.oj.service.AiSettingService;
import com.hjl.oj.service.CompanionConversationService;
import com.hjl.oj.service.CompanionMessageService;
import com.hjl.oj.service.CompanionSessionService;
import com.hjl.oj.service.CompanionTraceService;
import com.hjl.oj.service.NoteService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.QuestionSubmitService;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.PartialThinking;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.service.Result;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.tool.ToolExecution;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CompanionServiceImplTest {

    private static final long USER_ID = 1L;

    private static final long QUESTION_ID = 2L;

    private static final long CONVERSATION_ID = 3L;

    private final QuestionService questionService = mock(QuestionService.class);

    private final QuestionSubmitService questionSubmitService = mock(QuestionSubmitService.class);

    private final AiSettingService aiSettingService = mock(AiSettingService.class);

    private final CompanionSessionService sessionService = mock(CompanionSessionService.class);

    private final CompanionConversationService conversationService = mock(CompanionConversationService.class);

    private final CompanionMessageService messageService = mock(CompanionMessageService.class);

    private final CompanionAssistantFactory assistantFactory = mock(CompanionAssistantFactory.class);

    private final CompanionPrompts prompts = mock(CompanionPrompts.class);

    private final MysqlChatMemoryStore memoryStore = mock(MysqlChatMemoryStore.class);

    private final AiCallGuard aiCallGuard = new AiCallGuard();

    private final AiSyncCallLimiter syncCallLimiter = new AiSyncCallLimiter(2);

    private final MemoryCompactor memoryCompactor = mock(MemoryCompactor.class);

    private final CompanionTraceService traceService = mock(CompanionTraceService.class);

    private CompanionServiceImpl service;

    private User user;

    private CompanionSession session;

    private CompanionConversation conversation;

    @BeforeEach
    void setUp() {
        AiProperties properties = new AiProperties();
        properties.setMode(AiMode.MOCK);
        properties.getCompanion().setPersonaName("鸭鸭");
        service = new CompanionServiceImpl(questionService, questionSubmitService, aiSettingService, sessionService,
                conversationService, messageService, assistantFactory, prompts, memoryCompactor, memoryStore,
                aiCallGuard, syncCallLimiter, new AiWorkers(Runnable::run), properties, mock(NoteService.class),
                traceService);
        user = new User();
        user.setId(USER_ID);
        Question question = new Question();
        question.setId(QUESTION_ID);
        when(questionService.getVisibleQuestion(eq(QUESTION_ID), any())).thenReturn(question);
        session = new CompanionSession();
        session.setId(9L);
        session.setUserId(USER_ID);
        session.setQuestionId(QUESTION_ID);
        session.setHintLevel(HintLadder.DEFAULT_LEVEL);
        session.setHintTrack("idea");
        session.setActiveConversationId(CONVERSATION_ID);
        when(sessionService.getOrCreate(USER_ID, QUESTION_ID)).thenReturn(session);
        conversation = new CompanionConversation();
        conversation.setId(CONVERSATION_ID);
        conversation.setUserId(USER_ID);
        conversation.setQuestionId(QUESTION_ID);
        conversation.setContextTokens(0);
        when(conversationService.getActive(session)).thenReturn(conversation);
        when(sessionService.find(USER_ID, QUESTION_ID)).thenReturn(session);
        when(conversationService.findActive(session)).thenReturn(conversation);
        when(conversationService.requireOwned(USER_ID, CONVERSATION_ID)).thenReturn(conversation);
        when(conversationService.requireOwned(USER_ID, 99L))
                .thenThrow(new BusinessException(ErrorCode.NOT_FOUND_ERROR, "对话不存在"));
        when(assistantFactory.turnMemory(any())).thenAnswer(invocation ->
                new TurnMemory(memoryStore, invocation.getArgument(0)));
        when(assistantFactory.conversationMemory(any())).thenReturn(mock(ChatMemory.class));
        when(messageService.reactionsSince(anyLong(), any(), anyInt())).thenReturn(List.of());
        when(aiSettingService.getHintMode(USER_ID)).thenReturn(HintModeEnum.GUIDED);
        when(aiSettingService.isSubmitReactionEnabled(USER_ID)).thenReturn(true);
        when(aiSettingService.getThinkingEffort(USER_ID)).thenReturn(ThinkingEffort.LOW);
        when(aiSettingService.getContextSetting(USER_ID)).thenReturn(new AiSettingService.ContextSetting(1_000_000, true));
        when(aiSettingService.requireCredential(USER_ID)).thenReturn(new AiCredential(null, "deepseek-flash"));
        when(prompts.systemMessage(any())).thenReturn("system");
        when(memoryStore.getMessages(any())).thenReturn(List.of());
        when(traceService.startTurn(anyLong(), anyLong(), anyLong(), anyString(), any()))
                .thenReturn(TraceRecorder.disabled());
    }

    @Test
    void sessionShowsNeutralStepsAndActiveConversation() {
        session.setHintLevel(2);

        CompanionSessionVO vo = service.getSession(user, QUESTION_ID);

        assertEquals(CONVERSATION_ID, vo.getConversationId());
        assertEquals(2, vo.getHintLevel());
        assertEquals(List.of("不插手", "搭把手", "手把手", "看答案"),
                vo.getHintSteps().stream().map(HintStepVO::getTitle).toList());
        assertTrue(vo.getHintSteps().stream().noneMatch(step -> step.getCodeScope().isBlank()));
    }

    @Test
    void openingAQuestionForTheFirstTimeCreatesNothing() {
        when(sessionService.find(USER_ID, QUESTION_ID)).thenReturn(null);

        CompanionSessionVO vo = service.getSession(user, QUESTION_ID);

        assertNull(vo.getConversationId());
        assertEquals(1, vo.getHintLevel());
        assertTrue(vo.getMessages().isEmpty());
        assertTrue(service.listConversations(user, QUESTION_ID).isEmpty());
        verify(sessionService, never()).getOrCreate(anyLong(), anyLong());
        verify(conversationService, never()).getActive(any());
        verify(messageService, never()).listLatest(anyLong(), any(), anyInt());
    }

    @Test
    void openingAQuestionWhoseConversationIsGoneCreatesNothingEither() {
        when(conversationService.findActive(session)).thenReturn(null);

        CompanionSessionVO vo = service.getSession(user, QUESTION_ID);

        assertNull(vo.getConversationId());
        verify(conversationService, never()).getActive(any());
    }

    @Test
    void listMessagesRejectsSomeoneElsesConversation() {
        assertThrows(BusinessException.class, () -> service.listMessages(user, 99L, null));
        verify(messageService, never()).listLatest(anyLong(), any(), anyInt());
    }

    @Test
    void reactRejectsSomeoneElsesSubmission() {
        when(questionSubmitService.getById(5L)).thenReturn(submission(5L, 99L, "Accepted"));

        BusinessException error = assertThrows(BusinessException.class, () -> service.react(user, reactRequest(5L)));

        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), error.getCode());
    }

    @Test
    void reactRejectsSubmissionStillJudging() {
        QuestionSubmit judging = submission(5L, USER_ID, "{}");
        judging.setStatus(QuestionSubmitStatusEnum.RUNNING.getValue());
        when(questionSubmitService.getById(5L)).thenReturn(judging);

        BusinessException error = assertThrows(BusinessException.class, () -> service.react(user, reactRequest(5L)));

        assertEquals(ErrorCode.PARAMS_ERROR.getCode(), error.getCode());
    }

    @Test
    void reactIsIdempotentPerSubmission() {
        when(questionSubmitService.getById(5L)).thenReturn(submission(5L, USER_ID, "Accepted"));
        CompanionMessage existing = new CompanionMessage();
        existing.setId(77L);
        existing.setSubmissionId(5L);
        existing.setMood("proud");
        existing.setContent("上次说过的话");
        when(messageService.findReaction(USER_ID, 5L)).thenReturn(existing);

        CompanionReactionVO vo = service.react(user, reactRequest(5L));

        assertEquals(77L, vo.getMessageId());
        assertEquals("上次说过的话", vo.getMessage());
        verify(assistantFactory, never()).reactionAssistant(any(), any());
    }

    @Test
    void reactSaysNothingWhenTheUserTurnedItOff() {
        when(questionSubmitService.getById(5L)).thenReturn(submission(5L, USER_ID, "Wrong Answer\n输入：[1]"));
        when(aiSettingService.isSubmitReactionEnabled(USER_ID)).thenReturn(false);

        assertNull(service.react(user, reactRequest(5L)));

        verify(assistantFactory, never()).reactionAssistant(any(), any());
        verify(messageService, never()).saveMessage(any(), any());
        // 别人的提交照样不认
        when(questionSubmitService.getById(6L)).thenReturn(submission(6L, 99L, "Accepted"));
        assertThrows(BusinessException.class, () -> service.react(user, reactRequest(6L)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void chatStillHearsAboutJudgedSubmissionsWhenReactionsAreOff() {
        when(aiSettingService.isSubmitReactionEnabled(USER_ID)).thenReturn(false);
        QuestionSubmit wrong = submission(6L, USER_ID, "Wrong Answer\n用例: 2");
        wrong.setCreateTime(new Date(1_700_000_000_000L));
        QuestionSubmit accepted = submission(7L, USER_ID, "Accepted");
        accepted.setCreateTime(new Date(1_700_000_060_000L));
        // 查出来是新的在前
        when(questionSubmitService.list(any(Wrapper.class))).thenReturn(List.of(accepted, wrong));
        // 关之前点评过的那次，带上当时说的话
        CompanionMessage said = new CompanionMessage();
        said.setSubmissionId(6L);
        said.setContent("差一点点");
        when(messageService.reactionsSince(anyLong(), any(), anyInt())).thenReturn(List.of(said));
        CompanionChatAssistant chatAssistant = mock(CompanionChatAssistant.class);
        when(chatAssistant.chat(anyString(), anyString())).thenAnswer(invocation -> new CompletingTokenStream());
        when(assistantFactory.chatAssistant(any(), any(), any(), any())).thenReturn(chatAssistant);
        when(prompts.chatMessage(any(), any(), anyString(), any(), anyString())).thenReturn("prompt");

        service.chat(user, chatRequest());

        ArgumentCaptor<String> events = ArgumentCaptor.forClass(String.class);
        verify(prompts).chatMessage(any(), any(), events.capture(), any(), eq("帮我看看"));
        String text = events.getValue();
        assertTrue(text.startsWith("【最近的提交与你的反应】"), text);
        assertTrue(text.contains("提交结果：答案错误；你当时说：差一点点"), text);
        assertTrue(text.indexOf("答案错误") < text.indexOf("提交结果：通过"), "按时间先后：" + text);
        assertFalse(text.substring(text.indexOf("提交结果：通过")).contains("你当时说"), text);
    }

    @Test
    void reactFallsBackWhenModelCannotBeCalled() {
        when(questionSubmitService.getById(5L)).thenReturn(submission(5L, USER_ID, "Wrong Answer\n输入：[1]"));
        when(aiSettingService.canCallModel(USER_ID)).thenReturn(false);
        when(messageService.recentReactionLines(USER_ID, QUESTION_ID, CompanionServiceImpl.RECENT_REACTION_LINES))
                .thenReturn(List.of());

        CompanionReactionVO vo = service.react(user, reactRequest(5L));

        assertTrue(vo.getFallback());
        assertFalse(vo.getMessage().isBlank());
        ArgumentCaptor<CompanionMessage> saved = ArgumentCaptor.forClass(CompanionMessage.class);
        verify(messageService).saveMessage(saved.capture(), eq(null));
        assertEquals(CompanionMessageTypeEnum.REACTION.getValue(), saved.getValue().getType());
        assertEquals(5L, saved.getValue().getSubmissionId());
        assertEquals(CONVERSATION_ID, saved.getValue().getConversationId());
        assertEquals(CONVERSATION_ID, vo.getConversationId());
        verify(assistantFactory, never()).reactionAssistant(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void hintUsesCurrentLevelAndOnlyUpdatesJudgedTrack() {
        session.setHintLevel(2);
        HintAnswer answer = new HintAnswer();
        answer.setTrack(HintTrackEnum.BUG);
        answer.setMessage("看看循环的结束条件");
        Result<HintAnswer> result = mock(Result.class);
        when(result.content()).thenReturn(answer);
        CompanionHintAssistant hintAssistant = mock(CompanionHintAssistant.class);
        when(hintAssistant.hint(anyString(), anyString())).thenReturn(result);
        when(assistantFactory.hintAssistant(any(), any())).thenReturn(hintAssistant);
        when(prompts.hintMessage(any(), any(), anyString(), anyString(), anyInt())).thenReturn("prompt");
        CompanionHintRequest request = new CompanionHintRequest();
        request.setConversationId(CONVERSATION_ID);

        CompanionHintVO vo = service.hint(user, request);

        assertEquals(2, vo.getHintLevel());
        assertEquals("手把手", vo.getStepTitle());
        assertNull(vo.getLevelSuggestion());
        verify(sessionService, never()).updateHintState(anyLong(), anyInt(), any());
        verify(sessionService).updateHintTrack(9L, HintTrackEnum.BUG);
        ArgumentCaptor<CompanionMessage> saved = ArgumentCaptor.forClass(CompanionMessage.class);
        verify(messageService).saveMessage(saved.capture(), eq(null));
        assertEquals(2, saved.getValue().getHintLevel());
        assertEquals(CONVERSATION_ID, saved.getValue().getConversationId());
        // 许可已释放：同一用户可以立刻再次占用
        aiCallGuard.acquire(USER_ID).close();
    }

    @Test
    @SuppressWarnings("unchecked")
    void aHintThatUsedUpItsLevelSuggestsTheNextOne() {
        HintAnswer answer = new HintAnswer();
        answer.setTrack(HintTrackEnum.IDEA);
        answer.setMessage("换个角度：想想排好序以后，相邻的两个数有什么关系");
        // 这段对话里这一档已经给过一条
        when(messageService.count(any(Wrapper.class))).thenReturn(1L);
        Result<HintAnswer> result = mock(Result.class);
        when(result.content()).thenReturn(answer);
        CompanionHintAssistant hintAssistant = mock(CompanionHintAssistant.class);
        when(hintAssistant.hint(anyString(), anyString())).thenReturn(result);
        when(assistantFactory.hintAssistant(any(), any())).thenReturn(hintAssistant);
        when(prompts.hintMessage(any(), any(), anyString(), anyString(), anyInt())).thenReturn("prompt");
        CompanionHintRequest request = new CompanionHintRequest();
        request.setConversationId(CONVERSATION_ID);

        CompanionHintVO vo = service.hint(user, request);

        assertEquals(2, vo.getLevelSuggestion().getLevel());
        assertEquals("手把手", vo.getLevelSuggestion().getTitle());
        verify(prompts).hintMessage(any(), any(), anyString(), anyString(), eq(1));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aHintEditRefusedByTheLevelSuggestsTheLevelThatAllowsIt() {
        HintEditAnswer edit = new HintEditAnswer();
        edit.setOldText("int a = 1;");
        edit.setNewText("int a = 1;\nfor (int i = 0; i < 3; i++) a += i;");
        edit.setReason("把循环写上");
        HintAnswer answer = new HintAnswer();
        answer.setTrack(HintTrackEnum.IDEA);
        answer.setMessage("先想想要循环几次");
        answer.setEdits(List.of(edit));
        Result<HintAnswer> result = mock(Result.class);
        when(result.content()).thenReturn(answer);
        CompanionHintAssistant hintAssistant = mock(CompanionHintAssistant.class);
        when(hintAssistant.hint(anyString(), anyString())).thenReturn(result);
        when(assistantFactory.hintAssistant(any(), any())).thenReturn(hintAssistant);
        when(prompts.hintMessage(any(), any(), anyString(), anyString(), anyInt())).thenReturn("prompt");
        CodeSnapshot snapshot = new CodeSnapshot();
        snapshot.setCode("int a = 1;\n");
        snapshot.setLanguage("java");
        CompanionHintRequest request = new CompanionHintRequest();
        request.setConversationId(CONVERSATION_ID);
        request.setSnapshot(snapshot);

        CompanionHintVO vo = service.hint(user, request);

        assertNull(vo.getCodeEdits());
        assertEquals(2, vo.getLevelSuggestion().getLevel());
        assertEquals("写解题逻辑", vo.getLevelSuggestion().getReason());
    }

    @Test
    void setLevelOnlyAcceptsZeroToTwo() {
        CompanionLevelRequest request = new CompanionLevelRequest();
        request.setQuestionId(QUESTION_ID);
        request.setLevel(HintLadder.SOLUTION_LEVEL);

        assertThrows(BusinessException.class, () -> service.setLevel(user, request));

        request.setLevel(0);
        assertEquals(0, service.setLevel(user, request).getHintLevel());
        verify(sessionService).updateHintState(eq(9L), eq(0), any());
    }

    @Test
    void deletingTheCurrentConversationRemovesEverythingAndSwitchesToAnother() {
        CompanionConversation other = new CompanionConversation();
        other.setId(61L);
        other.setUserId(USER_ID);
        other.setQuestionId(QUESTION_ID);
        other.setContextTokens(0);
        when(conversationService.activateLatest(session)).thenReturn(other);

        CompanionSessionVO vo = service.deleteConversation(user, deleteRequest(CONVERSATION_ID));

        assertEquals(61L, vo.getConversationId());
        verify(messageService).remove(any(Wrapper.class));
        verify(traceService).deleteByConversation(CONVERSATION_ID);
        verify(conversationService).removeById(CONVERSATION_ID);
    }

    @Test
    void deletingAnotherConversationKeepsTheCurrentOne() {
        CompanionConversation old = new CompanionConversation();
        old.setId(62L);
        old.setUserId(USER_ID);
        old.setQuestionId(QUESTION_ID);
        when(conversationService.requireOwned(USER_ID, 62L)).thenReturn(old);

        CompanionSessionVO vo = service.deleteConversation(user, deleteRequest(62L));

        assertEquals(CONVERSATION_ID, vo.getConversationId());
        verify(conversationService).removeById(62L);
        verify(conversationService, never()).activateLatest(any());
    }

    @Test
    void conversationsAreNotDeletedWhileTheDuckIsAnsweringOrByOthers() {
        try (AiCallGuard.Permit ignored = aiCallGuard.acquire(USER_ID)) {
            assertThrows(BusinessException.class, () -> service.deleteConversation(user, deleteRequest(CONVERSATION_ID)));
        }
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(),
                assertThrows(BusinessException.class, () -> service.deleteConversation(user, deleteRequest(99L))).getCode());
        verify(conversationService, never()).removeById(any(Serializable.class));
    }

    private static CompanionDeleteConversationRequest deleteRequest(long conversationId) {
        CompanionDeleteConversationRequest request = new CompanionDeleteConversationRequest();
        request.setConversationId(conversationId);
        return request;
    }

    @Test
    @SuppressWarnings("unchecked")
    void chatOffersToolsByLevel() {
        CompanionChatAssistant chatAssistant = mock(CompanionChatAssistant.class);
        when(chatAssistant.chat(anyString(), anyString())).thenAnswer(invocation -> new CompletingTokenStream());
        when(assistantFactory.chatAssistant(any(), any(), any(), any())).thenReturn(chatAssistant);
        when(prompts.chatMessage(any(), any(), anyString(), any(), anyString())).thenReturn("prompt");

        service.chat(user, chatRequest());
        session.setHintLevel(0);
        service.chat(user, chatRequest());
        when(aiSettingService.getHintMode(USER_ID)).thenReturn(HintModeEnum.DIRECT);
        service.chat(user, chatRequest());

        ArgumentCaptor<List<Object>> tools = ArgumentCaptor.forClass(List.class);
        verify(assistantFactory, times(3)).chatAssistant(any(), any(), tools.capture(), any());
        List<Object> helping = tools.getAllValues().get(0);
        List<Object> handsOff = tools.getAllValues().get(1);
        List<Object> direct = tools.getAllValues().get(2);
        assertTrue(helping.stream().anyMatch(SubmissionHistoryTools.class::isInstance));
        assertTrue(helping.stream().anyMatch(CodeEditTools.class::isInstance));
        assertFalse(helping.stream().anyMatch(CodeRewriteTools.class::isInstance));
        assertTrue(helping.stream().anyMatch(LevelTools.class::isInstance));
        assertTrue(helping.stream().anyMatch(NoteTools.class::isInstance));
        // 不插手：不给改代码工具，但能请用户调档
        assertFalse(handsOff.stream().anyMatch(CodeEditTools.class::isInstance));
        assertTrue(handsOff.stream().anyMatch(LevelTools.class::isInstance));
        // 有问必答等于看答案：能整体替换，不用调档
        assertTrue(direct.stream().anyMatch(CodeRewriteTools.class::isInstance));
        assertFalse(direct.stream().anyMatch(LevelTools.class::isInstance));
        // 流式回答收尾：陪练的回答落库、上下文占用更新
        verify(conversationService, times(3)).updateContextTokens(eq(CONVERSATION_ID), eq(1500));
    }

    @Test
    void chatWithQuoteSavesItAndTitlesTheConversation() {
        CompanionChatAssistant chatAssistant = mock(CompanionChatAssistant.class);
        when(chatAssistant.chat(anyString(), anyString())).thenAnswer(invocation -> new CompletingTokenStream());
        when(assistantFactory.chatAssistant(any(), any(), any(), any())).thenReturn(chatAssistant);
        when(prompts.chatMessage(any(), any(), anyString(), any(), anyString())).thenReturn("prompt");
        CompanionChatRequest request = chatRequest();
        CodeQuote quote = new CodeQuote();
        quote.setStartLine(1);
        quote.setEndLine(1);
        quote.setCode("a = 1");
        request.setQuote(quote);

        service.chat(user, request);

        verify(conversationService).activate(session, conversation);
        verify(prompts).chatMessage(any(), any(), anyString(), eq(quote), eq("帮我看看"));
        verify(messageService).saveUserMessage(conversation, CompanionMessageTypeEnum.CHAT, "帮我看看", quote);
        verify(conversationService).titleIfAbsent(CONVERSATION_ID, "帮我看看");
    }

    @Test
    void chatRejectsQuoteWithBadLines() {
        CompanionChatRequest request = chatRequest();
        CodeQuote quote = new CodeQuote();
        quote.setStartLine(3);
        quote.setEndLine(2);
        quote.setCode("x");
        request.setQuote(quote);

        BusinessException error = assertThrows(BusinessException.class, () -> service.chat(user, request));

        assertEquals(ErrorCode.PARAMS_ERROR.getCode(), error.getCode());
        verify(messageService, never()).saveUserMessage(any(), any(), anyString(), any());
    }

    @Test
    void chatRejectsSecondConcurrentRequestOfSameUser() {
        AiCallGuard.Permit busy = aiCallGuard.acquire(USER_ID);
        try {
            BusinessException error = assertThrows(BusinessException.class, () -> service.chat(user, chatRequest()));
            assertEquals(ErrorCode.AI_BUSY.getCode(), error.getCode());
        } finally {
            busy.close();
        }
    }

    @Test
    void contextTokensComeFromTheLastModelCall() {
        ChatResponse total = ChatResponse.builder()
                .aiMessage(AiMessage.from("done"))
                .tokenUsage(new TokenUsage(1000, 200))
                .build();

        assertEquals(700 + 150, CompanionServiceImpl.lastCallContextTokens(total, 300, 50));
    }

    /**
     * 启动后立即以完整回答结束的 TokenStream，模拟一次没有工具调用的流式回答
     */
    @Test
    void aChatTurnReadsTheMemoryOnceAndWritesItOnceAtTheEnd() {
        realMemoryOverTheTurn();
        CompanionChatAssistant chatAssistant = mock(CompanionChatAssistant.class);
        when(chatAssistant.chat(anyString(), anyString())).thenAnswer(invocation -> new CompletingTokenStream());
        when(assistantFactory.chatAssistant(any(), any(), any(), any())).thenAnswer(invocation -> {
            addTurnLikeTheAiService(invocation.getArgument(1));
            return chatAssistant;
        });
        when(prompts.chatMessage(any(), any(), anyString(), any(), anyString())).thenReturn("prompt");

        service.chat(user, chatRequest());

        verify(memoryStore, times(1)).getMessages(new ConversationMemoryId(CONVERSATION_ID));
        ArgumentCaptor<List<ChatMessage>> written = listCaptor();
        verify(memoryStore, times(1)).updateMessages(eq(new ConversationMemoryId(CONVERSATION_ID)), written.capture());
        assertEquals(5, written.getValue().size());
        assertInstanceOf(ToolExecutionResultMessage.class, written.getValue().get(3));
    }

    @Test
    void aChatThatFailsKeepsWhatHappenedBeforeTheError() {
        realMemoryOverTheTurn();
        CompanionChatAssistant chatAssistant = mock(CompanionChatAssistant.class);
        when(chatAssistant.chat(anyString(), anyString())).thenAnswer(invocation -> new FailingTokenStream());
        when(assistantFactory.chatAssistant(any(), any(), any(), any())).thenAnswer(invocation -> {
            ChatMemory memory = invocation.getArgument(1);
            memory.add(UserMessage.from("prompt"));
            return chatAssistant;
        });
        when(prompts.chatMessage(any(), any(), anyString(), any(), anyString())).thenReturn("prompt");

        service.chat(user, chatRequest());

        ArgumentCaptor<List<ChatMessage>> written = listCaptor();
        verify(memoryStore, times(1)).updateMessages(any(), written.capture());
        assertEquals(1, written.getValue().size());
        // 出错以后这个人能接着发
        aiCallGuard.acquire(USER_ID).close();
    }

    @Test
    void autoCompactionStartsAtAnAbsoluteNumberOfTokens() {
        when(memoryStore.getMessages(any())).thenReturn(rounds(9));
        conversation.setContextTokens(70_000);
        streamingChat();

        service.chat(user, chatRequest());

        // 窗口 100 万的 80% 要 80 万 token，6.4 万就压了；至少攒够 4 轮才压
        verify(memoryCompactor).compact(any(TurnMemory.class), eq(new ConversationMemoryId(CONVERSATION_ID)), any(),
                eq("system"), eq(4), eq(4), any(), any());
    }

    @Test
    void compactionGetsEveryQuestionOfTheConversation() {
        when(memoryStore.getMessages(any())).thenReturn(rounds(9));
        conversation.setContextTokens(70_000);
        streamingChat();
        UserQuestions questions = new UserQuestions(List.of("上次压缩前的问题"), List.of("问题 1", "问题 2"));
        when(messageService.userQuestions(CONVERSATION_ID)).thenReturn(questions);

        service.chat(user, chatRequest());

        verify(memoryCompactor).compact(any(TurnMemory.class), any(), any(), any(), anyInt(), anyInt(), eq(questions),
                any());
    }

    @Test
    void withAutoCompactionOffItWaitsUntilTheWindowIsNearlyFull() {
        when(aiSettingService.getContextSetting(USER_ID)).thenReturn(new AiSettingService.ContextSetting(1_000_000, false));
        when(memoryStore.getMessages(any())).thenReturn(rounds(9));
        conversation.setContextTokens(700_000);
        streamingChat();

        service.chat(user, chatRequest());
        verify(memoryCompactor, never()).compact(any(), any(), any(), any(), anyInt(), anyInt(), any(), any());

        conversation.setContextTokens(800_000);
        service.chat(user, chatRequest());
        verify(memoryCompactor).compact(any(TurnMemory.class), any(), any(), any(), eq(4), eq(4), any(), any());
    }

    @Test
    void autoCompactionWaitsForEnoughRoundsAndBelowTheLine() {
        when(memoryStore.getMessages(any())).thenReturn(rounds(6));
        conversation.setContextTokens(70_000);
        streamingChat();

        service.chat(user, chatRequest());
        conversation.setContextTokens(60_000);
        when(memoryStore.getMessages(any())).thenReturn(rounds(20));
        service.chat(user, chatRequest());

        verify(memoryCompactor, never()).compact(any(), any(), any(), any(), anyInt(), anyInt(), any(), any());
        // 没压也不留一轮空的轨迹
        verify(traceService, never()).startTurn(anyLong(), anyLong(), anyLong(),
                eq(CompanionMessageTypeEnum.COMPACTION.getValue()), any());
    }

    @Test
    void contextUsageShowsWhereAutoCompactionStarts() {
        when(memoryStore.getMessages(any())).thenReturn(rounds(1));
        CompanionHintRequest request = new CompanionHintRequest();
        request.setConversationId(CONVERSATION_ID);
        stubHint("先想想");

        CompanionHintVO vo = service.hint(user, request);

        assertEquals(64_000, vo.getContextUsage().getCompactTokens());
        assertEquals(0.064, vo.getContextUsage().getCompactRatio(), 1e-9);
        assertEquals(1_000_000, vo.getContextUsage().getLimitTokens());
    }

    @Test
    void contextUsageWithAutoCompactionOffHasOnlyTheRatio() {
        when(aiSettingService.getContextSetting(USER_ID)).thenReturn(new AiSettingService.ContextSetting(1_000_000, false));
        when(memoryStore.getMessages(any())).thenReturn(rounds(1));
        CompanionHintRequest request = new CompanionHintRequest();
        request.setConversationId(CONVERSATION_ID);
        stubHint("先想想");

        CompanionHintVO vo = service.hint(user, request);

        assertNull(vo.getContextUsage().getCompactTokens());
        assertEquals(0.8, vo.getContextUsage().getCompactRatio(), 1e-9);
    }

    @Test
    void aHintIsRefusedWhileTheSiteIsBusyAndTheUserCanAskAgainLater() {
        AiSyncCallLimiter.Permit first = syncCallLimiter.acquire();
        AiSyncCallLimiter.Permit second = syncCallLimiter.acquire();
        CompanionHintRequest request = new CompanionHintRequest();
        request.setConversationId(CONVERSATION_ID);
        stubHint("先想想");

        BusinessException error = assertThrows(BusinessException.class, () -> service.hint(user, request));

        assertEquals(ErrorCode.AI_OVERLOADED.getCode(), error.getCode());
        verify(assistantFactory, never()).hintAssistant(any(), any());
        first.close();
        second.close();
        assertEquals("先想想", service.hint(user, request).getMessage());
        assertEquals(0, syncCallLimiter.inUse());
    }

    @Test
    void aReactionUsesAFallbackWhileTheSiteIsBusy() {
        when(questionSubmitService.getById(5L)).thenReturn(submission(5L, USER_ID, "Accepted"));
        when(aiSettingService.canCallModel(USER_ID)).thenReturn(true);
        when(messageService.recentReactionLines(USER_ID, QUESTION_ID, CompanionServiceImpl.RECENT_REACTION_LINES))
                .thenReturn(List.of());
        AiSyncCallLimiter.Permit first = syncCallLimiter.acquire();
        AiSyncCallLimiter.Permit second = syncCallLimiter.acquire();

        CompanionReactionVO vo = service.react(user, reactRequest(5L));

        assertTrue(vo.getFallback());
        verify(assistantFactory, never()).reactionAssistant(any(), any());
        first.close();
        second.close();
    }

    @Test
    @SuppressWarnings("unchecked")
    void twoRequestsForTheSameSubmissionCallTheModelOnce() throws Exception {
        when(questionSubmitService.getById(5L)).thenReturn(submission(5L, USER_ID, "Accepted"));
        when(aiSettingService.canCallModel(USER_ID)).thenReturn(true);
        when(messageService.recentReactionLines(USER_ID, QUESTION_ID, CompanionServiceImpl.RECENT_REACTION_LINES))
                .thenReturn(List.of());
        CountDownLatch calling = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        ReactionAnswer said = new ReactionAnswer();
        said.setMood(CompanionMoodEnum.PROUD);
        said.setIntensity(2);
        said.setMessage("过了！");
        Result<ReactionAnswer> result = mock(Result.class);
        when(result.content()).thenReturn(said);
        CompanionReactionAssistant reactionAssistant = (systemPrompt, message) -> {
            calling.countDown();
            try {
                answer.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return result;
        };
        when(assistantFactory.reactionAssistant(any(), any())).thenReturn(reactionAssistant);
        when(messageService.saveMessage(any(), any())).thenAnswer(invocation -> {
            CompanionMessage message = invocation.getArgument(0);
            message.setId(88L);
            return message;
        });

        CompletableFuture<CompanionReactionVO> first = CompletableFuture.supplyAsync(
                () -> service.react(user, reactRequest(5L)));
        assertTrue(calling.await(5, TimeUnit.SECONDS));
        CompletableFuture<CompanionReactionVO> second = CompletableFuture.supplyAsync(
                () -> service.react(user, reactRequest(5L)));
        Thread.sleep(100);
        assertFalse(second.isDone(), "第二次等着第一次的结果");
        answer.countDown();

        assertEquals(88L, first.get(5, TimeUnit.SECONDS).getMessageId());
        assertEquals(88L, second.get(5, TimeUnit.SECONDS).getMessageId());
        assertEquals("过了！", second.get().getMessage());
        verify(assistantFactory, times(1)).reactionAssistant(any(), any());
        verify(messageService, times(1)).saveMessage(any(), any());
    }

    @Test
    void aStreamedHintIsSavedLikeAOneShotHint() {
        when(memoryStore.getMessages(any())).thenReturn(rounds(1));
        CompanionHintStreamAssistant hintAssistant = mock(CompanionHintStreamAssistant.class);
        when(hintAssistant.hint(anyString(), anyString())).thenAnswer(invocation -> new CompletingTokenStream(
                "{\"track\":\"BUG\",\"message\":\"看看第 3 行的边界\",\"edits\":[]}"));
        when(assistantFactory.hintStreamAssistant(any(), any())).thenReturn(hintAssistant);
        when(prompts.hintMessage(any(), any(), anyString(), anyString(), anyInt())).thenReturn("prompt");

        service.hintStream(user, hintRequest());

        // JSON 格式说明和一次性的提示一样加在用户消息后面
        verify(hintAssistant).hint("system", "prompt" + CompanionHintStreamAssistant.FORMAT);
        ArgumentCaptor<CompanionMessage> saved = ArgumentCaptor.forClass(CompanionMessage.class);
        verify(messageService).saveMessage(saved.capture(), any());
        assertEquals("看看第 3 行的边界", saved.getValue().getContent());
        assertEquals(CompanionMessageTypeEnum.HINT.getValue(), saved.getValue().getType());
        verify(sessionService).updateHintTrack(9L, HintTrackEnum.BUG);
        // 做完了才还调用许可
        aiCallGuard.acquire(USER_ID).close();
    }

    @Test
    void aStreamedHintUsesWhatItCanFromAnAnswerThatIsNotQuiteRight() {
        HintAnswer answer = CompanionServiceImpl.parseStreamedHint("{\"track\":\"MAYBE\",\"message\":\"先想想\","
                + "\"edits\":[{\"oldText\":\"a\"},{\"oldText\":\"b\",\"newText\":\"c\"}]}", "先想想",
                TraceRecorder.disabled());
        assertNull(answer.getTrack());
        assertEquals("先想想", answer.getMessage());
        assertEquals(1, answer.getEdits().size());

        // JSON 写到一半断了：用已经推给页面的字
        assertEquals("写到一半", CompanionServiceImpl.parseStreamedHint("{\"track\":\"IDEA\",\"message\":\"写到一半",
                "写到一半", TraceRecorder.disabled()).getMessage());

        BusinessException error = assertThrows(BusinessException.class, () ->
                CompanionServiceImpl.parseStreamedHint("{\"track\":\"IDEA\"}", "", TraceRecorder.disabled()));
        assertEquals(ErrorCode.AI_UPSTREAM_ERROR.getCode(), error.getCode());
    }

    @Test
    void aChatThatBreaksBeforeTheModelStartsTellsTheStreamAndFreesTheUser() {
        when(prompts.chatMessage(any(), any(), anyString(), any(), anyString())).thenThrow(new IllegalStateException("坏了"));

        // 推流已经开始了：错误发进流里，不抛给 Controller
        service.chat(user, chatRequest());

        aiCallGuard.acquire(USER_ID).close();
    }

    @Test
    void aStreamedCompactionFoldsTheConversation() {
        when(memoryStore.getMessages(any())).thenReturn(rounds(6));
        when(messageService.userQuestions(anyLong())).thenReturn(UserQuestions.none());
        when(memoryCompactor.compact(any(), any(), any(), any(), anyInt(), anyInt(), any(), any()))
                .thenReturn(Optional.of(new MemoryCompactor.CompactionResult("笔记", 5, 1, 500)));

        service.compactStream(user, compactRequest());

        verify(memoryCompactor).compact(any(TurnMemory.class), any(), any(), any(), eq(4), eq(1), any(), any());
        verify(conversationService).updateContextTokens(CONVERSATION_ID, 500);
        aiCallGuard.acquire(USER_ID).close();
        assertEquals(0, syncCallLimiter.inUse());
    }

    @Test
    void aStreamedCompactionWhileTheSiteIsBusyDoesNotLockTheUser() {
        AiSyncCallLimiter.Permit first = syncCallLimiter.acquire();
        AiSyncCallLimiter.Permit second = syncCallLimiter.acquire();
        when(memoryStore.getMessages(any())).thenReturn(rounds(6));

        service.compactStream(user, compactRequest());

        verify(memoryCompactor, never()).compact(any(), any(), any(), any(), anyInt(), anyInt(), any(), any());
        aiCallGuard.acquire(USER_ID).close();
        first.close();
        second.close();
        assertEquals(0, syncCallLimiter.inUse());
    }

    /**
     * 对话记忆用真的 MessageWindowChatMemory，读写落到这一轮的 TurnMemory
     */
    private void realMemoryOverTheTurn() {
        when(assistantFactory.conversationMemory(any())).thenAnswer(invocation -> {
            TurnMemory turn = invocation.getArgument(0);
            return MessageWindowChatMemory.builder().id(turn.id()).maxMessages(100).chatMemoryStore(turn).build();
        });
    }

    /**
     * 像 AI Service 那样一条条加进记忆：系统、用户、发起工具调用、工具结果、回答
     */
    private static void addTurnLikeTheAiService(ChatMemory memory) {
        ToolExecutionRequest call = ToolExecutionRequest.builder().id("t1").name("listMySubmissions")
                .arguments("{}").build();
        memory.add(SystemMessage.from("system"));
        memory.add(UserMessage.from("prompt"));
        memory.messages();
        memory.add(AiMessage.from(List.of(call)));
        memory.add(ToolExecutionResultMessage.from(call, "[]"));
        memory.messages();
        memory.add(AiMessage.from("看第 1 行"));
    }

    private void streamingChat() {
        CompanionChatAssistant chatAssistant = mock(CompanionChatAssistant.class);
        when(chatAssistant.chat(anyString(), anyString())).thenAnswer(invocation -> new CompletingTokenStream());
        when(assistantFactory.chatAssistant(any(), any(), any(), any())).thenReturn(chatAssistant);
        when(prompts.chatMessage(any(), any(), anyString(), any(), anyString())).thenReturn("prompt");
        when(messageService.userQuestions(anyLong())).thenReturn(UserQuestions.none());
    }

    @SuppressWarnings("unchecked")
    private void stubHint(String text) {
        HintAnswer answer = new HintAnswer();
        answer.setTrack(HintTrackEnum.IDEA);
        answer.setMessage(text);
        Result<HintAnswer> result = mock(Result.class);
        when(result.content()).thenReturn(answer);
        CompanionHintAssistant hintAssistant = mock(CompanionHintAssistant.class);
        when(hintAssistant.hint(anyString(), anyString())).thenReturn(result);
        when(assistantFactory.hintAssistant(any(), any())).thenReturn(hintAssistant);
        when(prompts.hintMessage(any(), any(), anyString(), anyString(), anyInt())).thenReturn("prompt");
    }

    private static List<ChatMessage> rounds(int count) {
        List<ChatMessage> messages = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            messages.add(UserMessage.from("问题 " + i));
            messages.add(AiMessage.from("回答 " + i));
        }
        return messages;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ArgumentCaptor<List<ChatMessage>> listCaptor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    }

    /**
     * 一开始就出错的流
     */
    private static final class FailingTokenStream implements TokenStream {

        private Consumer<Throwable> errorHandler = error -> {
        };

        @Override
        public TokenStream onPartialResponse(Consumer<String> handler) {
            return this;
        }

        @Override
        public TokenStream onPartialThinking(Consumer<PartialThinking> handler) {
            return this;
        }

        @Override
        public TokenStream onIntermediateResponse(Consumer<ChatResponse> handler) {
            return this;
        }

        @Override
        public TokenStream onRetrieved(Consumer<List<Content>> handler) {
            return this;
        }

        @Override
        public TokenStream onToolExecuted(Consumer<ToolExecution> handler) {
            return this;
        }

        @Override
        public TokenStream onCompleteResponse(Consumer<ChatResponse> handler) {
            return this;
        }

        @Override
        public TokenStream onError(Consumer<Throwable> handler) {
            this.errorHandler = handler;
            return this;
        }

        @Override
        public TokenStream ignoreErrors() {
            return this;
        }

        @Override
        public void start() {
            errorHandler.accept(new RuntimeException("连接断了"));
        }
    }

    private static final class CompletingTokenStream implements TokenStream {

        private final String text;

        private Consumer<String> partialHandler = text -> {
        };

        private Consumer<ChatResponse> completeHandler = response -> {
        };

        @Override
        public TokenStream onPartialResponse(Consumer<String> handler) {
            this.partialHandler = handler;
            return this;
        }

        @Override
        public TokenStream onPartialThinking(Consumer<PartialThinking> handler) {
            return this;
        }

        @Override
        public TokenStream onIntermediateResponse(Consumer<ChatResponse> handler) {
            return this;
        }

        @Override
        public TokenStream onRetrieved(Consumer<List<Content>> handler) {
            return this;
        }

        @Override
        public TokenStream onToolExecuted(Consumer<ToolExecution> handler) {
            return this;
        }

        @Override
        public TokenStream onCompleteResponse(Consumer<ChatResponse> handler) {
            this.completeHandler = handler;
            return this;
        }

        @Override
        public TokenStream onError(Consumer<Throwable> handler) {
            return this;
        }

        @Override
        public TokenStream ignoreErrors() {
            return this;
        }

        CompletingTokenStream() {
            this("看第 1 行");
        }

        /**
         * 回答按 5 个字符一段吐出来
         */
        CompletingTokenStream(String text) {
            this.text = text;
        }

        @Override
        public void start() {
            for (int start = 0; start < text.length(); start += 5) {
                partialHandler.accept(text.substring(start, Math.min(text.length(), start + 5)));
            }
            completeHandler.accept(ChatResponse.builder()
                    .aiMessage(AiMessage.from(text))
                    .tokenUsage(new TokenUsage(1200, 300))
                    .build());
        }
    }

    private static CompanionChatRequest chatRequest() {
        CodeSnapshot snapshot = new CodeSnapshot();
        snapshot.setCode("int a = 1;");
        snapshot.setLanguage("java");
        CompanionChatRequest request = new CompanionChatRequest();
        request.setConversationId(CONVERSATION_ID);
        request.setMessage("帮我看看");
        request.setSnapshot(snapshot);
        return request;
    }

    private static CompanionHintRequest hintRequest() {
        CompanionHintRequest request = new CompanionHintRequest();
        request.setConversationId(CONVERSATION_ID);
        return request;
    }

    private static CompanionCompactRequest compactRequest() {
        CompanionCompactRequest request = new CompanionCompactRequest();
        request.setConversationId(CONVERSATION_ID);
        return request;
    }

    private static CompanionReactRequest reactRequest(long submissionId) {
        CompanionReactRequest request = new CompanionReactRequest();
        request.setSubmissionId(submissionId);
        return request;
    }

    private static QuestionSubmit submission(long id, long userId, String message) {
        JudgeInfo judgeInfo = new JudgeInfo();
        judgeInfo.setMessage(message);
        QuestionSubmit submit = new QuestionSubmit();
        submit.setId(id);
        submit.setUserId(userId);
        submit.setQuestionId(QUESTION_ID);
        submit.setStatus(QuestionSubmitStatusEnum.SUCCEED.getValue());
        submit.setJudgeInfo(JSONUtil.toJsonStr(judgeInfo));
        return submit;
    }
}
