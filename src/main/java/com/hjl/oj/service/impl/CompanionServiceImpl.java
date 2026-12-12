package com.hjl.oj.service.impl;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hjl.oj.ai.call.AiCallGuard;
import com.hjl.oj.ai.call.AiErrorTranslator;
import com.hjl.oj.ai.call.AiSyncCallLimiter;
import com.hjl.oj.ai.config.AiMode;
import com.hjl.oj.ai.config.AiProperties;
import com.hjl.oj.ai.key.AiCredential;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.companion.assistant.CompanionAssistantFactory;
import com.hjl.oj.companion.assistant.HintAnswer;
import com.hjl.oj.companion.assistant.HintEditAnswer;
import com.hjl.oj.companion.assistant.ReactionAnswer;
import com.hjl.oj.companion.context.SubmissionFacts;
import com.hjl.oj.companion.context.SubmissionFactsBuilder;
import com.hjl.oj.companion.context.Verdict;
import com.hjl.oj.companion.context.VerdictClassifier;
import com.hjl.oj.companion.edit.CodeEditProposal;
import com.hjl.oj.companion.edit.CodeEditSession;
import com.hjl.oj.companion.hint.EditPermission;
import com.hjl.oj.companion.hint.HintLadder;
import com.hjl.oj.companion.hint.HintState;
import com.hjl.oj.companion.hint.LevelSuggestion;
import com.hjl.oj.companion.memory.ConversationMemoryId;
import com.hjl.oj.companion.memory.MemoryCompactor;
import com.hjl.oj.companion.memory.MemoryTranscript;
import com.hjl.oj.companion.memory.MysqlChatMemoryStore;
import com.hjl.oj.companion.memory.TurnMemory;
import com.hjl.oj.companion.memory.UserQuestions;
import com.hjl.oj.companion.note.NoteEditSession;
import com.hjl.oj.companion.note.NoteProposal;
import com.hjl.oj.companion.prompt.CompanionPrompts;
import com.hjl.oj.companion.reaction.FallbackReactions;
import com.hjl.oj.companion.stream.CompanionSse;
import com.hjl.oj.companion.tool.CodeEditTools;
import com.hjl.oj.companion.tool.CodeRewriteTools;
import com.hjl.oj.companion.tool.LevelTools;
import com.hjl.oj.companion.tool.NoteTools;
import com.hjl.oj.companion.trace.TraceRecorder;
import com.hjl.oj.companion.tool.SubmissionHistoryTools;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.model.dto.companion.CodeQuote;
import com.hjl.oj.model.dto.companion.CodeSnapshot;
import com.hjl.oj.model.dto.companion.CompanionChatRequest;
import com.hjl.oj.model.dto.companion.CompanionCompactRequest;
import com.hjl.oj.model.dto.companion.CompanionDeleteConversationRequest;
import com.hjl.oj.model.dto.companion.CompanionHintRequest;
import com.hjl.oj.model.dto.companion.CompanionLevelRequest;
import com.hjl.oj.model.dto.companion.CompanionNewConversationRequest;
import com.hjl.oj.model.dto.companion.CompanionReactRequest;
import com.hjl.oj.model.dto.companion.CompanionSolutionRequest;
import com.hjl.oj.model.dto.companion.CompanionSwitchConversationRequest;
import com.hjl.oj.model.entity.CompanionConversation;
import com.hjl.oj.model.entity.CompanionMessage;
import com.hjl.oj.model.entity.CompanionSession;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.CompanionMessageTypeEnum;
import com.hjl.oj.model.enums.CompanionMoodEnum;
import com.hjl.oj.model.enums.CompanionRoleEnum;
import com.hjl.oj.model.enums.HintModeEnum;
import com.hjl.oj.model.enums.HintTrackEnum;
import com.hjl.oj.model.enums.QuestionSubmitStatusEnum;
import com.hjl.oj.model.vo.CompanionCompactionVO;
import com.hjl.oj.model.vo.CompanionConversationVO;
import com.hjl.oj.model.vo.CompanionHintStateVO;
import com.hjl.oj.model.vo.CompanionHintVO;
import com.hjl.oj.model.vo.CompanionMessageVO;
import com.hjl.oj.model.vo.CompanionReactionVO;
import com.hjl.oj.model.vo.CompanionSessionVO;
import com.hjl.oj.model.vo.CompanionStreamDoneVO;
import com.hjl.oj.model.vo.ContextUsageVO;
import com.hjl.oj.model.vo.HintStepVO;
import com.hjl.oj.service.AiSettingService;
import com.hjl.oj.service.CompanionConversationService;
import com.hjl.oj.service.CompanionMessageService;
import com.hjl.oj.service.CompanionService;
import com.hjl.oj.service.CompanionSessionService;
import com.hjl.oj.service.CompanionTraceService;
import com.hjl.oj.service.NoteService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.QuestionSubmitService;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.exception.LangChain4jException;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.Result;
import dev.langchain4j.service.TokenStream;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * AI 陪练编排。每个调用模型的流程都是：校验 → 取凭证 → 占用调用许可 → 必要时自动压缩记忆 → 调用模型 → 落库，
 * 任何一步失败都释放许可。
 */
@Slf4j
@Service
public class CompanionServiceImpl implements CompanionService {

    static final long STREAM_TIMEOUT_MILLIS = 5 * 60 * 1000L;

    static final int MAX_MESSAGE_CHARS = 2000;

    static final int MAX_REQUEST_CODE_CHARS = 100_000;

    /**
     * 不挂记忆的调用（提示、反应）里，对话回顾的最大字符数
     */
    static final int TRANSCRIPT_CHARS = 6000;

    static final int RECENT_REACTION_LINES = 3;

    static final int RECENT_EVENT_LIMIT = 5;

    static final int PREVIOUS_SUBMISSION_LIMIT = 20;

    static final int MAX_QUOTE_CHARS = 4000;

    private static final Pattern CODE_BLOCK = Pattern.compile("```[\\w+#-]*\\n(.*?)```", Pattern.DOTALL);

    private static final DateTimeFormatter EVENT_TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("Asia/Shanghai"));

    private static final String HINT_MEMORY_NOTE = "【场景】用户点了「提示」，当时的档位是「%s」。";

    private static final String SOLUTION_USER_TEXT = "我想看答案";

    /**
     * 轨迹里记提示附带的、没采用的修改
     */
    private static final String HINT_EDIT_STEP = "提示附带的修改";

    private final QuestionService questionService;

    private final QuestionSubmitService questionSubmitService;

    private final AiSettingService aiSettingService;

    private final CompanionSessionService companionSessionService;

    private final CompanionConversationService companionConversationService;

    private final CompanionMessageService companionMessageService;

    private final CompanionAssistantFactory assistantFactory;

    private final CompanionPrompts companionPrompts;

    private final MemoryCompactor memoryCompactor;

    private final MysqlChatMemoryStore chatMemoryStore;

    private final AiCallGuard aiCallGuard;

    private final AiSyncCallLimiter syncCallLimiter;

    private final AiProperties aiProperties;

    private final NoteService noteService;

    private final CompanionTraceService companionTraceService;

    /**
     * 正在生成的提交后反应（按提交 id）：同一次提交同时来了两次（两个标签页）时只调用一次模型，后来的等着用同一个结果
     */
    private final Map<Long, CompletableFuture<CompanionReactionVO>> reacting = new ConcurrentHashMap<>();

    public CompanionServiceImpl(QuestionService questionService, QuestionSubmitService questionSubmitService,
                                AiSettingService aiSettingService, CompanionSessionService companionSessionService,
                                CompanionConversationService companionConversationService,
                                CompanionMessageService companionMessageService,
                                CompanionAssistantFactory assistantFactory, CompanionPrompts companionPrompts,
                                MemoryCompactor memoryCompactor, MysqlChatMemoryStore chatMemoryStore,
                                AiCallGuard aiCallGuard, AiSyncCallLimiter syncCallLimiter, AiProperties aiProperties,
                                NoteService noteService, CompanionTraceService companionTraceService) {
        this.questionService = questionService;
        this.questionSubmitService = questionSubmitService;
        this.aiSettingService = aiSettingService;
        this.companionSessionService = companionSessionService;
        this.companionConversationService = companionConversationService;
        this.companionMessageService = companionMessageService;
        this.assistantFactory = assistantFactory;
        this.companionPrompts = companionPrompts;
        this.memoryCompactor = memoryCompactor;
        this.chatMemoryStore = chatMemoryStore;
        this.aiCallGuard = aiCallGuard;
        this.syncCallLimiter = syncCallLimiter;
        this.aiProperties = aiProperties;
        this.noteService = noteService;
        this.companionTraceService = companionTraceService;
    }

    // region 会话与对话

    @Override
    public CompanionSessionVO getSession(User loginUser, long questionId) {
        requireQuestion(questionId, loginUser);
        // 每打开一道题页面都来取一次：只读，不建会话和对话。还没有的给默认档位、没有对话（conversationId 为空），
        // 第一次说话（页面先开一段对话）、调档、提交后反应时才建
        CompanionSession session = companionSessionService.find(loginUser.getId(), questionId);
        if (session == null) {
            session = new CompanionSession();
            session.setUserId(loginUser.getId());
            session.setQuestionId(questionId);
            session.setHintLevel(HintLadder.DEFAULT_LEVEL);
            session.setHintTrack(HintTrackEnum.IDEA.getValue());
            return sessionVO(session, null);
        }
        return sessionVO(session, companionConversationService.findActive(session));
    }

    @Override
    public List<CompanionMessageVO> listMessages(User loginUser, long conversationId, Long beforeId) {
        companionConversationService.requireOwned(loginUser.getId(), conversationId);
        int pageSize = aiProperties.getCompanion().getHistoryPageSize();
        return companionMessageService.listLatest(conversationId, beforeId, pageSize).stream()
                .map(companionMessageService::toVO)
                .toList();
    }

    @Override
    public List<CompanionConversationVO> listConversations(User loginUser, long questionId) {
        requireQuestion(questionId, loginUser);
        CompanionSession session = companionSessionService.find(loginUser.getId(), questionId);
        return session == null ? List.of() : companionConversationService.listForQuestion(session);
    }

    @Override
    public CompanionSessionVO newConversation(User loginUser, CompanionNewConversationRequest request) {
        if (request == null || request.getQuestionId() == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        requireQuestion(request.getQuestionId(), loginUser);
        CompanionSession session = companionSessionService.getOrCreate(loginUser.getId(), request.getQuestionId());
        return sessionVO(session, companionConversationService.startNew(session));
    }

    @Override
    public CompanionSessionVO switchConversation(User loginUser, CompanionSwitchConversationRequest request) {
        if (request == null || request.getConversationId() == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        Target target = target(loginUser, request.getConversationId());
        return sessionVO(target.session(), target.conversation());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CompanionSessionVO deleteConversation(User loginUser, CompanionDeleteConversationRequest request) {
        if (request == null || request.getConversationId() == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        long userId = loginUser.getId();
        CompanionConversation conversation = companionConversationService.requireOwned(userId,
                request.getConversationId());
        // 鸭鸭正在回答时不删：回答结束还要往这段对话里写消息
        try (AiCallGuard.Permit ignored = aiCallGuard.acquire(userId)) {
            CompanionSession session = companionSessionService.getOrCreate(userId, conversation.getQuestionId());
            long id = conversation.getId();
            companionMessageService.remove(new QueryWrapper<CompanionMessage>().eq("conversationId", id));
            companionTraceService.deleteByConversation(id);
            companionConversationService.removeById(id);
            CompanionConversation active = Objects.equals(session.getActiveConversationId(), id)
                    ? companionConversationService.activateLatest(session)
                    : companionConversationService.getActive(session);
            return sessionVO(session, active);
        }
    }

    /**
     * @param conversation 当前对话；还没有对话时为 null（conversationId 为空、没有消息）
     */
    private CompanionSessionVO sessionVO(CompanionSession session, CompanionConversation conversation) {
        long userId = session.getUserId();
        HintState state = hintState(session, aiSettingService.getHintMode(userId));
        int pageSize = aiProperties.getCompanion().getHistoryPageSize();
        List<CompanionMessage> messages = conversation == null ? List.of()
                : companionMessageService.listLatest(conversation.getId(), null, pageSize + 1);
        boolean hasMore = messages.size() > pageSize;
        if (hasMore) {
            messages = messages.subList(1, messages.size());
        }

        CompanionSessionVO vo = new CompanionSessionVO();
        vo.setQuestionId(session.getQuestionId());
        vo.setConversationId(conversation == null ? null : conversation.getId());
        vo.setHintLevel(state.unlockedLevel());
        vo.setEffectiveLevel(state.effectiveLevel());
        vo.setHintMode(state.mode().getValue());
        vo.setThinkingEffort(aiSettingService.getThinkingEffort(userId).getValue());
        vo.setHintSteps(HintLadder.steps().stream()
                .map(step -> new HintStepVO(step.level(), step.title(), step.description(), step.codeScope()))
                .toList());
        vo.setCanCallModel(aiSettingService.canCallModel(userId));
        vo.setMockMode(aiProperties.getMode() == AiMode.MOCK);
        vo.setPersonaName(aiProperties.getCompanion().getPersonaName());
        vo.setContextUsage(contextUsage(userId, conversation == null ? null : conversation.getContextTokens(), false));
        vo.setMessages(messages.stream().map(companionMessageService::toVO).toList());
        vo.setHasMoreMessages(hasMore);
        return vo;
    }

    // endregion

    // region 提交后反应

    @Override
    public CompanionReactionVO react(User loginUser, CompanionReactRequest request) {
        if (request == null || request.getSubmissionId() == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        long userId = loginUser.getId();
        QuestionSubmit submission = questionSubmitService.getById(request.getSubmissionId());
        if (submission == null || !Long.valueOf(userId).equals(submission.getUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR);
        }
        // 关了提交后点评：什么都不说，也不留记录（页面关了开关就不会来调，没刷新的旧页面调到这里也只是没有回应）
        if (!aiSettingService.isSubmitReactionEnabled(userId)) {
            return null;
        }
        Verdict verdict = VerdictClassifier.classify(submission);
        if (!verdict.terminal()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "还在判题中，结果出来后再调用");
        }
        long submissionId = submission.getId();
        CompletableFuture<CompanionReactionVO> mine = new CompletableFuture<>();
        CompletableFuture<CompanionReactionVO> running = reacting.putIfAbsent(submissionId, mine);
        if (running != null) {
            return awaitReaction(running);
        }
        try {
            // 占住以后再查：前一次刚生成完、已经从 reacting 里拿掉的，这里能查到它存下的那条
            CompanionMessage existing = companionMessageService.findReaction(userId, submissionId);
            CompanionReactionVO vo = existing != null ? reactionVO(existing, false)
                    : generateReaction(loginUser, submission, verdict);
            mine.complete(vo);
            return vo;
        } catch (RuntimeException e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            reacting.remove(submissionId, mine);
        }
    }

    /**
     * 等同一次提交正在生成的反应
     */
    private CompanionReactionVO awaitReaction(CompletableFuture<CompanionReactionVO> running) {
        // 一次模型调用加一次护栏重答
        long timeoutMillis = aiProperties.getDeepseek().getTimeout().toMillis() * 2 + 5000;
        try {
            return running.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw new BusinessException(ErrorCode.SYSTEM_ERROR);
        } catch (TimeoutException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private CompanionReactionVO generateReaction(User loginUser, QuestionSubmit submission, Verdict verdict) {
        long userId = loginUser.getId();
        long questionId = submission.getQuestionId();
        Question question = requireQuestion(questionId, loginUser);
        CompanionSession session = companionSessionService.getOrCreate(userId, questionId);
        CompanionConversation conversation = companionConversationService.getActive(session);
        HintState state = hintState(session, aiSettingService.getHintMode(userId));
        List<String> recentLines = companionMessageService.recentReactionLines(userId, questionId, RECENT_REACTION_LINES);

        ReactionAnswer answer = null;
        TraceRecorder trace = null;
        RuntimeException failure = null;
        // 全站同时调用模型的满了就直接用兜底话术，不排队占着请求线程
        boolean canCallModel = aiSettingService.canCallModel(userId);
        Optional<AiSyncCallLimiter.Permit> permit = canCallModel ? syncCallLimiter.tryAcquire() : Optional.empty();
        if (canCallModel && permit.isEmpty()) {
            log.info("同时进行的 AI 调用已满，陪练反应改用兜底话术 submissionId={}", submission.getId());
        }
        if (permit.isPresent()) {
            try (AiSyncCallLimiter.Permit ignored = permit.get()) {
                trace = companionTraceService.startTurn(userId, questionId, conversation.getId(),
                        CompanionMessageTypeEnum.REACTION.getValue(), "提交了代码，判题结果：" + verdict.getText());
                SubmissionFacts facts = submissionFacts(submission, question);
                String transcript = MemoryTranscript.render(
                        chatMemoryStore.getMessages(new ConversationMemoryId(conversation.getId())), TRANSCRIPT_CHARS);
                String prompt = companionPrompts.reactionMessage(state, facts, submission.getCode(),
                        submission.getLanguage(), recentLines, transcript);
                answer = assistantFactory.reactionAssistant(aiSettingService.requireCredential(userId), trace)
                        .react(companionPrompts.systemMessage(question), prompt)
                        .content();
            } catch (RuntimeException e) {
                failure = e;
                log.warn("陪练反应调用失败，改用兜底话术 submissionId={}, error={}", submission.getId(), e.toString());
            }
        }
        boolean fallback = answer == null;
        if (fallback) {
            answer = FallbackReactions.pick(verdict, state.track(), recentLines, ThreadLocalRandom.current());
        }
        HintTrackEnum track = answer.getTrack() == null ? state.track() : answer.getTrack();

        CompanionMessage message = new CompanionMessage();
        message.setUserId(userId);
        message.setQuestionId(questionId);
        message.setConversationId(conversation.getId());
        message.setRole(CompanionRoleEnum.ASSISTANT.getValue());
        message.setType(CompanionMessageTypeEnum.REACTION.getValue());
        message.setHintTrack(track.getValue());
        message.setMood(answer.getMood() == null ? CompanionMoodEnum.THOUGHTFUL.getValue() : answer.getMood().getValue());
        message.setMoodIntensity(answer.getIntensity() == null ? 1 : answer.getIntensity());
        message.setSubmissionId(submission.getId());
        message.setContent(answer.getMessage());
        companionMessageService.saveMessage(message, null);
        if (trace != null) {
            if (fallback) {
                trace.fallback(message.getId(), failure);
            } else {
                trace.finish(message.getId());
            }
        }
        if (track != state.track()) {
            companionSessionService.updateHintTrack(session.getId(), track);
        }
        return reactionVO(message, fallback);
    }

    private SubmissionFacts submissionFacts(QuestionSubmit submission, Question question) {
        int attemptNumber = Math.toIntExact(questionSubmitService.count(new QueryWrapper<QuestionSubmit>()
                .eq("userId", submission.getUserId())
                .eq("questionId", submission.getQuestionId())
                .le("id", submission.getId())));
        List<QuestionSubmit> previous = questionSubmitService.list(new QueryWrapper<QuestionSubmit>()
                .select("id", "judgeInfo", "status", "createTime")
                .eq("userId", submission.getUserId())
                .eq("questionId", submission.getQuestionId())
                .lt("id", submission.getId())
                .orderByDesc("id")
                .last("limit " + PREVIOUS_SUBMISSION_LIMIT));
        return SubmissionFactsBuilder.build(submission, previous, attemptNumber, CompanionPrompts.parseJudgeConfig(question));
    }

    private static CompanionReactionVO reactionVO(CompanionMessage message, boolean fallback) {
        CompanionReactionVO vo = new CompanionReactionVO();
        vo.setMessageId(message.getId());
        vo.setSubmissionId(message.getSubmissionId());
        vo.setMood(message.getMood());
        vo.setMoodIntensity(message.getMoodIntensity());
        vo.setConversationId(message.getConversationId());
        vo.setMessage(message.getContent());
        vo.setFallback(fallback);
        return vo;
    }

    // endregion

    // region 聊天

    @Override
    public SseEmitter chat(User loginUser, CompanionChatRequest request) {
        if (request == null || request.getConversationId() == null || StringUtils.isBlank(request.getMessage())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "消息不能为空");
        }
        if (request.getMessage().length() > MAX_MESSAGE_CHARS) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "消息太长了，最多 " + MAX_MESSAGE_CHARS + " 个字");
        }
        CodeSnapshot snapshot = requireSnapshot(request.getSnapshot());
        CodeQuote quote = normalizeQuote(request.getQuote());
        long userId = loginUser.getId();
        Target target = target(loginUser, request.getConversationId());
        AiCredential credential = aiSettingService.requireCredential(userId);
        AiCallGuard.Permit permit = aiCallGuard.acquire(userId);
        TurnMemory memory = assistantFactory.turnMemory(target.memoryId());
        TraceRecorder trace = null;
        try {
            HintState state = hintState(target.session(), aiSettingService.getHintMode(userId));
            String systemPrompt = companionPrompts.systemMessage(target.question());
            boolean compacted = compactIfNeeded(target, credential, systemPrompt, memory, false);

            LevelSuggestion suggestion = new LevelSuggestion(state.effectiveLevel());
            CodeEditSession editSession = new CodeEditSession(snapshot.getCode(), snapshot.getLanguage(),
                    state.editPermission(), suggestion);
            List<Object> tools = new ArrayList<>();
            tools.add(new SubmissionHistoryTools(userId, target.questionId(), questionSubmitService,
                    aiProperties.getCompanion().getRecentSubmissionCount(),
                    aiProperties.getCompanion().getMaxToolResultChars()));
            // 按档给工具：不插手不给改代码工具，看答案才能整体替换，还没到看答案时可以请用户调档
            if (state.editPermission() != EditPermission.NONE) {
                tools.add(new CodeEditTools(editSession));
            }
            if (state.editPermission() == EditPermission.UNRESTRICTED) {
                tools.add(new CodeRewriteTools(editSession));
            }
            if (state.effectiveLevel() < HintLadder.SOLUTION_LEVEL) {
                tools.add(new LevelTools(suggestion));
            }
            NoteEditSession noteSession = new NoteEditSession(loginUser, target.questionId(),
                    target.question().getTitle(), state.effectiveLevel(), snapshot.getCode(), snapshot.getLanguage(),
                    noteService);
            tools.add(new NoteTools(loginUser, target.questionId(), noteService, noteSession,
                    aiProperties.getCompanion().getMaxToolResultChars()));
            String userText = request.getMessage().strip();
            String userPrompt = companionPrompts.chatMessage(state, snapshot, recentEvents(target), quote, userText);
            companionMessageService.saveUserMessage(target.conversation(), CompanionMessageTypeEnum.CHAT, userText, quote);
            companionConversationService.titleIfAbsent(target.conversation().getId(), userText);

            trace = startTrace(target, CompanionMessageTypeEnum.CHAT, userText);
            TokenStream stream = assistantFactory
                    .chatAssistant(credential, assistantFactory.conversationMemory(memory), tools, trace)
                    .chat(systemPrompt, userPrompt);
            return streamAnswer(stream, permit, target, memory, state, editSession, noteSession, suggestion, trace,
                    CompanionMessageTypeEnum.CHAT, compacted, Function.identity());
        } catch (RuntimeException e) {
            permit.close();
            flushQuietly(memory);
            if (trace != null) {
                trace.fail(e);
            }
            throw aiFailure(e);
        }
    }

    /**
     * 引用的代码为空时当作没有引用；行号缺失或代码过长时拒绝
     */
    private static CodeQuote normalizeQuote(CodeQuote quote) {
        if (quote == null || StringUtils.isBlank(quote.getCode())) {
            return null;
        }
        if (quote.getCode().length() > MAX_QUOTE_CHARS) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "选中的代码太长了，最多 " + MAX_QUOTE_CHARS + " 个字符");
        }
        if (quote.getStartLine() == null || quote.getEndLine() == null
                || quote.getStartLine() < 1 || quote.getEndLine() < quote.getStartLine()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "引用代码的行号不正确");
        }
        return quote;
    }

    // endregion

    // region 提示

    @Override
    public CompanionHintVO hint(User loginUser, CompanionHintRequest request) {
        if (request == null || request.getConversationId() == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        CodeSnapshot snapshot = requireSnapshot(request.getSnapshot());
        long userId = loginUser.getId();
        Target target = target(loginUser, request.getConversationId());
        AiCredential credential = aiSettingService.requireCredential(userId);
        TurnMemory memory = assistantFactory.turnMemory(target.memoryId());
        TraceRecorder trace = null;
        try (AiCallGuard.Permit ignored = aiCallGuard.acquire(userId);
             AiSyncCallLimiter.Permit ignoredSync = syncCallLimiter.acquire()) {
            CompanionSession session = target.session();
            HintState state = hintState(session, aiSettingService.getHintMode(userId));
            String systemPrompt = companionPrompts.systemMessage(target.question());
            compactIfNeeded(target, credential, systemPrompt, memory, true);

            String recentEvents = recentEvents(target);
            String transcript = MemoryTranscript.render(memory.messages(), TRANSCRIPT_CHARS);
            trace = startTrace(target, CompanionMessageTypeEnum.HINT,
                    "要一条提示（" + HintLadder.title(state.effectiveLevel()) + "）");
            // 这段对话里这一档给过几条：第几步由这里定，不让模型自己数
            int given = Math.toIntExact(companionMessageService.count(new QueryWrapper<CompanionMessage>()
                    .eq("conversationId", target.conversation().getId())
                    .eq("type", CompanionMessageTypeEnum.HINT.getValue())
                    .eq("hintLevel", state.effectiveLevel())));
            Result<HintAnswer> result = assistantFactory.hintAssistant(credential, trace)
                    .hint(systemPrompt, companionPrompts.hintMessage(state, snapshot, recentEvents, transcript, given));
            HintAnswer answer = result.content();
            String thinking = thinkingOf(result);

            HintTrackEnum track = answer.getTrack() == null ? state.track() : answer.getTrack();
            HintState answered = new HintState(track, state.unlockedLevel(), state.mode());
            LevelSuggestion suggestion = new LevelSuggestion(answered.effectiveLevel());
            CodeEditProposal proposal = applyHintEdits(answer.getEdits(), snapshot, answered.editPermission(),
                    suggestion, trace);
            if (track != state.track()) {
                companionSessionService.updateHintTrack(session.getId(), track);
            }

            // 提示不挂记忆，这里把这一轮补进对话记忆，之后聊天时陪练知道自己给过什么提示
            int level = answered.effectiveLevel();
            ChatMemory chatMemory = assistantFactory.conversationMemory(memory);
            chatMemory.add(UserMessage.from(String.format(HINT_MEMORY_NOTE, HintLadder.title(level))
                    + (recentEvents.isEmpty() ? "" : "\n\n" + recentEvents)));
            chatMemory.add(AiMessage.builder().text(answer.getMessage()).thinking(thinking).build());
            memory.flush();

            CompanionMessage message = assistantMessage(target, CompanionMessageTypeEnum.HINT, track);
            message.setHintLevel(level);
            message.setContent(answer.getMessage());
            message.setThinking(thinking);
            companionMessageService.saveMessage(message, proposal);
            trace.finish(message.getId());

            CompanionHintVO vo = new CompanionHintVO();
            vo.setMessageId(message.getId());
            vo.setHintLevel(level);
            vo.setStepTitle(HintLadder.title(level));
            vo.setMessage(answer.getMessage());
            vo.setThinking(thinking);
            vo.setCodeEdits(proposal);
            vo.setContextUsage(contextUsage(userId, target.conversation().getContextTokens(), false));
            // 这一档给过一条以后再要：说到头了，建议调到下一档
            if (given >= 1) {
                suggestion.offer(level + 1, "多说一点");
            }
            suggestion.offerFromText(answer.getMessage());
            vo.setLevelSuggestion(suggestion.toVO().orElse(null));
            return vo;
        } catch (RuntimeException e) {
            // 出错之前可能已经压缩过上下文（压缩的那条消息已经存了），记忆跟着写回去
            flushQuietly(memory);
            if (trace != null) {
                trace.fail(e);
            }
            throw aiFailure(e);
        }
    }

    /**
     * 提示里附带的修改同样走修改会话：唯一匹配和权限校验不通过的不采用，记进轨迹；被档位拦下的记调档建议
     */
    private CodeEditProposal applyHintEdits(List<HintEditAnswer> edits, CodeSnapshot snapshot, EditPermission permission,
                                           LevelSuggestion suggestion, TraceRecorder trace) {
        if (edits == null || edits.isEmpty()) {
            return null;
        }
        CodeEditSession editSession = new CodeEditSession(snapshot.getCode(), snapshot.getLanguage(), permission,
                suggestion);
        for (HintEditAnswer edit : edits) {
            String result = editSession.replace(edit.getOldText(), edit.getNewText(), edit.getReason());
            if (!result.startsWith("已记录")) {
                trace.recordCheck(HINT_EDIT_STEP, JSONUtil.toJsonStr(edit), result);
            }
        }
        return editSession.proposal().orElse(null);
    }

    // endregion

    // region 看答案

    @Override
    public SseEmitter solution(User loginUser, CompanionSolutionRequest request) {
        if (request == null || request.getConversationId() == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        CodeSnapshot snapshot = requireSnapshot(request.getSnapshot());
        long userId = loginUser.getId();
        Target target = target(loginUser, request.getConversationId());
        AiCredential credential = aiSettingService.requireCredential(userId);
        AiCallGuard.Permit permit = aiCallGuard.acquire(userId);
        TurnMemory memory = assistantFactory.turnMemory(target.memoryId());
        TraceRecorder trace = null;
        try {
            CompanionSession session = target.session();
            HintState state = hintState(session, aiSettingService.getHintMode(userId)).withLevel(HintLadder.SOLUTION_LEVEL);
            companionSessionService.updateHintState(session.getId(), HintLadder.SOLUTION_LEVEL, state.track());
            String systemPrompt = companionPrompts.systemMessage(target.question());
            boolean compacted = compactIfNeeded(target, credential, systemPrompt, memory, false);
            companionMessageService.saveUserMessage(target.conversation(), CompanionMessageTypeEnum.SOLUTION,
                    SOLUTION_USER_TEXT, null);

            CodeEditSession editSession = new CodeEditSession(snapshot.getCode(), snapshot.getLanguage(),
                    EditPermission.UNRESTRICTED);
            trace = startTrace(target, CompanionMessageTypeEnum.SOLUTION, SOLUTION_USER_TEXT);
            TokenStream stream = assistantFactory
                    .solutionAssistant(credential, assistantFactory.conversationMemory(memory), trace)
                    .solve(systemPrompt, companionPrompts.solutionMessage(state, snapshot));
            // 参考代码不走工具：从回答里取最后一个代码块，作为整体替换建议
            Function<String, String> extractCode = answer -> {
                Matcher matcher = CODE_BLOCK.matcher(answer);
                String code = null;
                while (matcher.find()) {
                    code = matcher.group(1);
                }
                if (code != null) {
                    editSession.rewrite(code, "参考代码");
                }
                return answer;
            };
            return streamAnswer(stream, permit, target, memory, state, editSession, null, null, trace,
                    CompanionMessageTypeEnum.SOLUTION, compacted, extractCode);
        } catch (RuntimeException e) {
            permit.close();
            flushQuietly(memory);
            if (trace != null) {
                trace.fail(e);
            }
            throw aiFailure(e);
        }
    }

    // endregion

    // region 档位与记忆整理

    @Override
    public CompanionHintStateVO setLevel(User loginUser, CompanionLevelRequest request) {
        if (request == null || request.getQuestionId() == null || request.getLevel() == null
                || request.getLevel() < HintLadder.MIN_LEVEL || request.getLevel() > HintLadder.MAX_HINT_LEVEL) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR,
                    "档位只能设为 0 到 " + HintLadder.MAX_HINT_LEVEL + "，看答案请点「看答案」");
        }
        long userId = loginUser.getId();
        requireQuestion(request.getQuestionId(), loginUser);
        CompanionSession session = companionSessionService.getOrCreate(userId, request.getQuestionId());
        HintTrackEnum track = HintTrackEnum.getEnumByValue(session.getHintTrack());
        companionSessionService.updateHintState(session.getId(), request.getLevel(), track);
        HintState state = new HintState(track, request.getLevel(), aiSettingService.getHintMode(userId));
        CompanionHintStateVO vo = new CompanionHintStateVO();
        vo.setQuestionId(request.getQuestionId());
        vo.setHintLevel(state.unlockedLevel());
        vo.setEffectiveLevel(state.effectiveLevel());
        return vo;
    }

    @Override
    public CompanionCompactionVO compact(User loginUser, CompanionCompactRequest request) {
        if (request == null || request.getConversationId() == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        long userId = loginUser.getId();
        Target target = target(loginUser, request.getConversationId());
        AiCredential credential = aiSettingService.requireCredential(userId);
        TurnMemory memory = assistantFactory.turnMemory(target.memoryId());
        try (AiCallGuard.Permit ignored = aiCallGuard.acquire(userId);
             AiSyncCallLimiter.Permit ignoredSync = syncCallLimiter.acquire()) {
            Optional<CompanionMessage> note = runCompaction(target, credential,
                    companionPrompts.systemMessage(target.question()), "手动压缩上下文", memory, 1);
            memory.flush();
            CompanionCompactionVO vo = new CompanionCompactionVO();
            vo.setCompacted(note.isPresent());
            note.ifPresent(message -> {
                vo.setMessageId(message.getId());
                vo.setNote(message.getContent());
            });
            vo.setContextUsage(contextUsage(userId, target.conversation().getContextTokens(), note.isPresent()));
            return vo;
        } catch (RuntimeException e) {
            throw aiFailure(e);
        }
    }

    /**
     * 上下文占用到了压缩线（{@link AiProperties.Companion#compactThreshold}，用户关了自动压缩时只有快满那条）时，
     * 在本轮调用前先压缩记忆。至少攒够 keep-recent-rounds 轮才压：最近几轮本身就很长时，不会每轮都多调用一次模型
     *
     * @param holdsSyncPermit 调用方已经占着同步调用的名额（提示）；没有时自己拿，拿不到这一轮先不压
     */
    private boolean compactIfNeeded(Target target, AiCredential credential, String systemPrompt, TurnMemory memory,
                                    boolean holdsSyncPermit) {
        AiSettingService.ContextSetting context = aiSettingService.getContextSetting(target.userId());
        Integer tokens = target.conversation().getContextTokens();
        int used = tokens == null ? 0 : tokens;
        AiProperties.Companion settings = aiProperties.getCompanion();
        if (used < settings.compactThreshold(context.contextWindow(), context.autoCompact())) {
            return false;
        }
        int keep = settings.getKeepRecentRounds();
        if (holdsSyncPermit) {
            return runCompaction(target, credential, systemPrompt, "上下文快满了，自动压缩", memory, keep).isPresent();
        }
        Optional<AiSyncCallLimiter.Permit> permit = syncCallLimiter.tryAcquire();
        if (permit.isEmpty()) {
            log.info("同时进行的 AI 调用已满，这一轮先不压缩上下文 conversationId={}", target.conversation().getId());
            return false;
        }
        try (AiSyncCallLimiter.Permit ignored = permit.get()) {
            return runCompaction(target, credential, systemPrompt, "上下文快满了，自动压缩", memory, keep).isPresent();
        }
    }

    /**
     * @param reason        写进轨迹：手动还是自动整理
     * @param memory        这一轮的记忆，压缩结果写进它，由调用方在这一轮结束时写回库里
     * @param minFoldRounds 至少有这么多轮可以整理才整理（见 MemoryCompactor）
     */
    private Optional<CompanionMessage> runCompaction(Target target, AiCredential credential, String systemPrompt,
                                                     String reason, TurnMemory memory, int minFoldRounds) {
        CompanionConversation conversation = target.conversation();
        int keep = aiProperties.getCompanion().getKeepRecentRounds();
        if (!MemoryCompactor.hasEnoughToFold(memory.messages(), keep, minFoldRounds)) {
            return Optional.empty();
        }
        UserQuestions questions = companionMessageService.userQuestions(conversation.getId());
        TraceRecorder trace = startTrace(target, CompanionMessageTypeEnum.COMPACTION, reason);
        try {
            Optional<MemoryCompactor.CompactionResult> result = memoryCompactor.compact(memory, target.memoryId(),
                    assistantFactory.compactionAssistant(credential, trace), systemPrompt, keep, minFoldRounds,
                    questions);
            if (result.isEmpty()) {
                // 对话太短，没什么可整理的：轨迹里不留这一轮
                trace.discard();
                return Optional.empty();
            }
            companionConversationService.updateContextTokens(conversation.getId(), result.get().estimatedTokens());
            conversation.setContextTokens(result.get().estimatedTokens());
            CompanionMessage message = assistantMessage(target, CompanionMessageTypeEnum.COMPACTION, null);
            message.setContent(result.get().note());
            companionMessageService.saveMessage(message, null);
            trace.finish(message.getId());
            return Optional.of(message);
        } catch (RuntimeException e) {
            trace.fail(e);
            throw e;
        }
    }

    // endregion

    // region 流式回答

    /**
     * 把 TokenStream 接到 SSE：正文和思考逐段推送，结束时落库、推送修改建议、笔记提议和 done，并更新上下文占用。
     *
     * @param noteSession  这一轮的笔记提议，没有笔记工具时为空
     * @param suggestion   这一轮的调档建议（模型调用 suggestLevel、改代码被档位拦下），看答案时为空
     * @param trace        这一轮的轨迹记录器：工具执行完交给它，结束时标记完成或出错
     * @param finishAnswer 结束时对完整回答的处理（参考解法用它提取代码），返回要保存的正文
     */
    private SseEmitter streamAnswer(TokenStream stream, AiCallGuard.Permit permit, Target target, TurnMemory memory,
                                    HintState state, CodeEditSession editSession, NoteEditSession noteSession,
                                    LevelSuggestion suggestion, TraceRecorder trace, CompanionMessageTypeEnum type,
                                    boolean compacted,
                                    Function<String, String> finishAnswer) {
        CompanionSse sse = new CompanionSse(STREAM_TIMEOUT_MILLIS);
        sse.onFinish(permit::close);
        StringBuilder answer = new StringBuilder();
        StringBuilder thinking = new StringBuilder();
        AtomicInteger intermediateInput = new AtomicInteger();
        AtomicInteger intermediateOutput = new AtomicInteger();
        stream.onPartialResponse(text -> {
                    answer.append(text);
                    sse.send(CompanionSse.EVENT_DELTA, Map.of("text", text));
                })
                .onPartialThinking(part -> {
                    thinking.append(part.text());
                    sse.send(CompanionSse.EVENT_THINKING, Map.of("text", part.text()));
                })
                .onToolExecuted(trace::recordTool)
                .onIntermediateResponse(response -> {
                    TokenUsage usage = response.tokenUsage();
                    if (usage != null) {
                        intermediateInput.addAndGet(nullToZero(usage.inputTokenCount()));
                        intermediateOutput.addAndGet(nullToZero(usage.outputTokenCount()));
                    }
                })
                .onCompleteResponse(response -> {
                    try {
                        // 这一轮的记忆（用户消息、工具往返、回答）在这里一次写回库里
                        memory.flush();
                        String content = finishAnswer.apply(answer.isEmpty() ? textOf(response) : answer.toString());
                        CodeEditProposal proposal = editSession.proposal().orElse(null);
                        List<NoteProposal> notes = noteSession == null ? List.of() : noteSession.proposals();
                        CompanionMessage message = assistantMessage(target, type, state.track());
                        message.setHintLevel(type == CompanionMessageTypeEnum.SOLUTION ? HintLadder.SOLUTION_LEVEL : null);
                        message.setContent(StringUtils.defaultIfBlank(content, "（没有回答内容）"));
                        message.setThinking(StringUtils.trimToNull(thinking.toString()));
                        companionMessageService.saveMessage(message, proposal, notes);
                        trace.finish(message.getId());

                        int contextTokens = lastCallContextTokens(response, intermediateInput.get(), intermediateOutput.get());
                        companionConversationService.updateContextTokens(target.conversation().getId(), contextTokens);
                        if (proposal != null) {
                            sse.send(CompanionSse.EVENT_EDITS, proposal);
                        }
                        if (!notes.isEmpty()) {
                            sse.send(CompanionSse.EVENT_NOTES, notes);
                        }
                        CompanionStreamDoneVO done = new CompanionStreamDoneVO();
                        done.setMessageId(message.getId());
                        done.setHintLevel(state.unlockedLevel());
                        done.setContextUsage(contextUsage(target.userId(), contextTokens, false));
                        done.setCompacted(compacted);
                        if (suggestion != null) {
                            suggestion.offerFromText(content);
                            done.setLevelSuggestion(suggestion.toVO().orElse(null));
                        }
                        sse.send(CompanionSse.EVENT_DONE, done);
                    } catch (RuntimeException e) {
                        log.error("陪练回答收尾失败 conversationId={}", target.conversation().getId(), e);
                        trace.fail(e);
                        sendError(sse, AiErrorTranslator.translate(e));
                    } finally {
                        sse.complete();
                        permit.close();
                    }
                })
                .onError(error -> {
                    // 出错之前的部分（用户消息、做过的工具调用）照旧留在记忆里
                    flushQuietly(memory);
                    BusinessException translated = AiErrorTranslator.translate(error);
                    log.warn("陪练流式回答失败 conversationId={}, code={}, error={}", target.conversation().getId(),
                            translated.getCode(), error.toString());
                    trace.fail(error);
                    sendError(sse, translated);
                    sse.complete();
                    permit.close();
                })
                .start();
        return sse.emitter();
    }

    /**
     * 结构化输出（提示）的思考过程：开了思考时在最后一次模型回复里
     */
    private static String thinkingOf(Result<?> result) {
        ChatResponse response = result.finalResponse();
        return response == null || response.aiMessage() == null ? null
                : StringUtils.trimToNull(response.aiMessage().thinking());
    }

    /**
     * 当前上下文 ≈ 最后一次调用的输入加输出；TokenStream 结束时给的是整轮（含工具往返）的累计值，要减去中间各次
     */
    static int lastCallContextTokens(ChatResponse response, int intermediateInput, int intermediateOutput) {
        TokenUsage total = response.tokenUsage();
        if (total == null) {
            return 0;
        }
        int lastInput = nullToZero(total.inputTokenCount()) - intermediateInput;
        int lastOutput = nullToZero(total.outputTokenCount()) - intermediateOutput;
        return Math.max(0, lastInput) + Math.max(0, lastOutput);
    }

    private static void sendError(CompanionSse sse, BusinessException error) {
        sse.send(CompanionSse.EVENT_ERROR, Map.of("code", error.getCode(), "message", error.getMessage()));
    }

    private static String textOf(ChatResponse response) {
        return response.aiMessage() == null ? "" : StringUtils.defaultString(response.aiMessage().text());
    }

    private static int nullToZero(Integer value) {
        return value == null ? 0 : value;
    }

    // endregion

    // region 公共

    /**
     * 当前用户能看到的题：待审核、没通过的题只有作者和管理员能问鸭鸭
     */
    private Question requireQuestion(long questionId, User loginUser) {
        return questionService.getVisibleQuestion(questionId, loginUser);
    }

    private static CodeSnapshot requireSnapshot(CodeSnapshot snapshot) {
        CodeSnapshot result = snapshot == null ? new CodeSnapshot() : snapshot;
        if (result.getCode() != null && result.getCode().length() > MAX_REQUEST_CODE_CHARS) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "代码太长了，最多 " + MAX_REQUEST_CODE_CHARS + " 个字符");
        }
        if (result.getCode() == null) {
            result.setCode("");
        }
        return result;
    }

    private static HintState hintState(CompanionSession session, HintModeEnum mode) {
        int level = session.getHintLevel() == null ? HintLadder.DEFAULT_LEVEL : session.getHintLevel();
        return new HintState(HintTrackEnum.getEnumByValue(session.getHintTrack()), level, mode);
    }

    /**
     * 关了自动压缩时压缩线只按窗口的比例，不给 compactTokens（换了模型时前端按比例画线）
     */
    private ContextUsageVO contextUsage(long userId, Integer usedTokens, boolean estimated) {
        int used = usedTokens == null ? 0 : usedTokens;
        AiSettingService.ContextSetting context = aiSettingService.getContextSetting(userId);
        int limit = context.contextWindow();
        AiProperties.Companion settings = aiProperties.getCompanion();
        int threshold = settings.compactThreshold(limit, context.autoCompact());
        return new ContextUsageVO(used, limit, limit == 0 ? 0 : (double) used / limit,
                limit == 0 ? settings.getCompactRatio() : (double) threshold / limit,
                context.autoCompact() ? threshold : null, estimated);
    }

    /**
     * 一次调用作用的对象：对话、它所属题目的会话和题目
     */
    private record Target(CompanionConversation conversation, CompanionSession session, Question question) {

        long userId() {
            return session.getUserId();
        }

        long questionId() {
            return session.getQuestionId();
        }

        ConversationMemoryId memoryId() {
            return new ConversationMemoryId(conversation.getId());
        }
    }

    /**
     * 取用户自己的对话，并把它设为当前对话（之后的提交反应记在这里）
     */
    private Target target(User loginUser, long conversationId) {
        long userId = loginUser.getId();
        CompanionConversation conversation = companionConversationService.requireOwned(userId, conversationId);
        Question question = requireQuestion(conversation.getQuestionId(), loginUser);
        CompanionSession session = companionSessionService.getOrCreate(userId, conversation.getQuestionId());
        companionConversationService.activate(session, conversation);
        return new Target(conversation, session, question);
    }

    private TraceRecorder startTrace(Target target, CompanionMessageTypeEnum type, String userText) {
        return companionTraceService.startTurn(target.userId(), target.questionId(), target.conversation().getId(),
                type.getValue(), userText);
    }

    private static CompanionMessage assistantMessage(Target target, CompanionMessageTypeEnum type, HintTrackEnum track) {
        CompanionMessage message = new CompanionMessage();
        message.setUserId(target.userId());
        message.setQuestionId(target.questionId());
        message.setConversationId(target.conversation().getId());
        message.setRole(CompanionRoleEnum.ASSISTANT.getValue());
        message.setType(type.getValue());
        message.setHintTrack(track == null ? null : track.getValue());
        return message;
    }

    /**
     * 上次写入记忆之后用户的提交和陪练当时的反应；会写进本轮用户消息，从而进入记忆
     */
    private String recentEvents(Target target) {
        CompanionConversation conversation = target.conversation();
        List<CompanionMessage> reactions = companionMessageService.reactionsSince(conversation.getId(),
                conversation.getMemoryUpdateTime(), RECENT_EVENT_LIMIT);
        if (!aiSettingService.isSubmitReactionEnabled(target.userId())) {
            return judgedSubmissionEvents(target, reactions);
        }
        if (reactions.isEmpty()) {
            return "";
        }
        Set<Long> submissionIds = reactions.stream()
                .map(CompanionMessage::getSubmissionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, QuestionSubmit> submissions = submissionIds.isEmpty() ? Map.of()
                : questionSubmitService.listByIds(submissionIds).stream()
                .collect(Collectors.toMap(QuestionSubmit::getId, Function.identity()));
        StringBuilder text = new StringBuilder("【").append(MemoryTranscript.RECENT_EVENTS).append("】\n");
        for (CompanionMessage reaction : reactions) {
            QuestionSubmit submission = submissions.get(reaction.getSubmissionId());
            String verdict = submission == null ? "未知" : VerdictClassifier.classify(submission).getText();
            String time = reaction.getCreateTime() == null ? "" : EVENT_TIME_FORMAT.format(reaction.getCreateTime().toInstant()) + " ";
            text.append("- ").append(time).append("提交结果：").append(verdict)
                    .append("；你当时说：").append(reaction.getContent()).append("\n");
        }
        return text.toString().strip();
    }

    /**
     * 关了提交后点评时没有点评记录：把上次写入记忆之后（新对话从建对话起）判完的提交告诉陪练，只有结果；
     * 关之前点评过的带上当时说的话。只在用户主动发消息时才随消息发给模型
     */
    private String judgedSubmissionEvents(Target target, List<CompanionMessage> reactions) {
        CompanionConversation conversation = target.conversation();
        Date since = conversation.getMemoryUpdateTime() != null ? conversation.getMemoryUpdateTime()
                : conversation.getCreateTime();
        List<QuestionSubmit> submissions = new ArrayList<>(questionSubmitService.list(new QueryWrapper<QuestionSubmit>()
                .select("id", "status", "judgeInfo", "createTime")
                .eq("userId", target.userId())
                .eq("questionId", target.questionId())
                .in("status", QuestionSubmitStatusEnum.SUCCEED.getValue(), QuestionSubmitStatusEnum.FAILED.getValue())
                .gt(since != null, "createTime", since)
                .orderByDesc("id")
                .last("limit " + RECENT_EVENT_LIMIT)));
        if (submissions.isEmpty()) {
            return "";
        }
        Collections.reverse(submissions);
        Map<Long, String> said = reactions.stream()
                .filter(reaction -> reaction.getSubmissionId() != null && reaction.getContent() != null)
                .collect(Collectors.toMap(CompanionMessage::getSubmissionId, CompanionMessage::getContent,
                        (first, second) -> second));
        StringBuilder text = new StringBuilder("【").append(MemoryTranscript.RECENT_EVENTS).append("】\n");
        for (QuestionSubmit submission : submissions) {
            String time = submission.getCreateTime() == null ? ""
                    : EVENT_TIME_FORMAT.format(submission.getCreateTime().toInstant()) + " ";
            text.append("- ").append(time).append("提交结果：").append(VerdictClassifier.classify(submission).getText());
            String content = said.get(submission.getId());
            if (content != null) {
                text.append("；你当时说：").append(content);
            }
            text.append("\n");
        }
        return text.toString().strip();
    }

    /**
     * 只把模型调用的异常翻译成给用户看的 AI 错误，其余异常（如数据库）照常抛出，由全局异常处理记为系统错误
     */
    /**
     * 出错收尾时写回这一轮的记忆；写不进去只记日志，不盖掉原来的错误
     */
    private static void flushQuietly(TurnMemory memory) {
        try {
            memory.flush();
        } catch (RuntimeException e) {
            log.error("写回陪练记忆失败 conversationId={}", memory.id().conversationId(), e);
        }
    }

    private static RuntimeException aiFailure(RuntimeException error) {
        if (error instanceof LangChain4jException) {
            return AiErrorTranslator.translate(error);
        }
        return error;
    }

    // endregion
}
