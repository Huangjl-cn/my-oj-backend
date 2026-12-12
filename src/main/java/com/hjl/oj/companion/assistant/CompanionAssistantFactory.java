package com.hjl.oj.companion.assistant;

import com.hjl.oj.ai.key.AiCredential;
import com.hjl.oj.ai.model.ChatModelOptions;
import com.hjl.oj.ai.model.ThinkingEffort;
import com.hjl.oj.ai.model.ChatModelProvider;
import com.hjl.oj.companion.guardrail.HintAnswerGuardrail;
import com.hjl.oj.companion.guardrail.ReactionAnswerGuardrail;
import com.hjl.oj.companion.memory.ConversationMemoryId;
import com.hjl.oj.companion.memory.MysqlChatMemoryStore;
import com.hjl.oj.companion.memory.TurnMemory;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.guardrail.config.OutputGuardrailsConfig;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.tool.ToolArgumentsErrorHandler;
import dev.langchain4j.service.tool.ToolExecutionErrorHandler;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 按请求组装陪练的各个 AI Service：每个用户的 Key、模型、记忆、工具和改代码权限都不同，所以不做成单例。
 */
@Component
public class CompanionAssistantFactory {

    /**
     * 记忆的安全上限：正常情况下靠压缩控制长度，这里只防止异常情况下无限增长
     */
    static final int MAX_MEMORY_MESSAGES = 1000;

    /**
     * 一轮回答里模型连续调用工具的上限
     */
    static final int MAX_SEQUENTIAL_TOOL_CALLS = 8;

    /**
     * 输出护栏：第一次回答加一次重答
     */
    static final int GUARDRAIL_MAX_ATTEMPTS = 2;

    private final ChatModelProvider chatModelProvider;

    private final MysqlChatMemoryStore chatMemoryStore;

    public CompanionAssistantFactory(ChatModelProvider chatModelProvider, MysqlChatMemoryStore chatMemoryStore) {
        this.chatModelProvider = chatModelProvider;
        this.chatMemoryStore = chatMemoryStore;
    }

    /**
     * 一轮里的对话记忆：读一次库，结束时调用方 flush 写一次（见 {@link TurnMemory}）
     */
    public TurnMemory turnMemory(ConversationMemoryId memoryId) {
        return new TurnMemory(chatMemoryStore, memoryId);
    }

    /**
     * 交给 AI Service 的对话记忆：系统消息始终放在最前（利于前缀缓存），读写都经过这一轮的记忆
     */
    public ChatMemory conversationMemory(TurnMemory turn) {
        return MessageWindowChatMemory.builder()
                .id(turn.id())
                .maxMessages(MAX_MEMORY_MESSAGES)
                .chatMemoryStore(turn)
                .alwaysKeepSystemMessageFirst(true)
                .build();
    }

    public CompanionChatAssistant chatAssistant(AiCredential credential, ChatMemory memory, List<Object> tools) {
        return chatAssistant(credential, memory, tools, null);
    }

    /**
     * @param trace 这一轮的轨迹记录器（挂在模型上，收每次模型调用），不记录时为 null；下同
     */
    public CompanionChatAssistant chatAssistant(AiCredential credential, ChatMemory memory, List<Object> tools,
                                                ChatModelListener trace) {
        return AiServices.builder(CompanionChatAssistant.class)
                .streamingChatModel(chatModelProvider.streamingChatModel(
                        options(credential, CompanionPurpose.CHAT, false, trace)))
                .chatMemory(memory)
                .tools(tools)
                .maxSequentialToolsInvocations(MAX_SEQUENTIAL_TOOL_CALLS)
                .hallucinatedToolNameStrategy(request ->
                        ToolExecutionResultMessage.from(request, "没有名为 " + request.name() + " 的工具，请只使用提供的工具"))
                // 参数写错时把原因告诉模型让它重试；工具内部的意外异常（如数据库错误）不发给模型，直接结束本轮
                .toolArgumentsErrorHandler(ToolArgumentsErrorHandler.sendExceptionMessageToLlm())
                .toolExecutionErrorHandler(ToolExecutionErrorHandler.failInvocationUnlessVisibleToLlm())
                .build();
    }

    public CompanionSolutionAssistant solutionAssistant(AiCredential credential, ChatMemory memory) {
        return solutionAssistant(credential, memory, null);
    }

    public CompanionSolutionAssistant solutionAssistant(AiCredential credential, ChatMemory memory,
                                                        ChatModelListener trace) {
        return AiServices.builder(CompanionSolutionAssistant.class)
                .streamingChatModel(chatModelProvider.streamingChatModel(
                        options(credential, CompanionPurpose.SOLUTION, false, trace)))
                .chatMemory(memory)
                .build();
    }

    public CompanionHintAssistant hintAssistant(AiCredential credential) {
        return hintAssistant(credential, null);
    }

    public CompanionHintAssistant hintAssistant(AiCredential credential, ChatModelListener trace) {
        return AiServices.builder(CompanionHintAssistant.class)
                .chatModel(chatModelProvider.chatModel(options(credential, CompanionPurpose.HINT, true, trace)))
                .outputGuardrails(new HintAnswerGuardrail())
                .outputGuardrailsConfig(OutputGuardrailsConfig.builder().maxRetries(GUARDRAIL_MAX_ATTEMPTS).build())
                .build();
    }

    /**
     * 流式的提示：JSON 模式、按用户的思考强度，和一次性的提示一样；没有输出护栏
     */
    public CompanionHintStreamAssistant hintStreamAssistant(AiCredential credential, ChatModelListener trace) {
        return AiServices.builder(CompanionHintStreamAssistant.class)
                .streamingChatModel(chatModelProvider.streamingChatModel(
                        options(credential, CompanionPurpose.HINT, true, trace)))
                .build();
    }

    public CompanionReactionAssistant reactionAssistant(AiCredential credential) {
        return reactionAssistant(credential, null);
    }

    public CompanionReactionAssistant reactionAssistant(AiCredential credential, ChatModelListener trace) {
        return AiServices.builder(CompanionReactionAssistant.class)
                .chatModel(chatModelProvider.chatModel(
                        options(credential, CompanionPurpose.REACTION, true, trace)))
                .outputGuardrails(new ReactionAnswerGuardrail())
                .outputGuardrailsConfig(OutputGuardrailsConfig.builder().maxRetries(GUARDRAIL_MAX_ATTEMPTS).build())
                .build();
    }

    public CompanionCompactionAssistant compactionAssistant(AiCredential credential) {
        return compactionAssistant(credential, null);
    }

    public CompanionCompactionAssistant compactionAssistant(AiCredential credential, ChatModelListener trace) {
        return AiServices.builder(CompanionCompactionAssistant.class)
                .chatModel(chatModelProvider.chatModel(
                        options(credential, CompanionPurpose.COMPACTION, false, trace)))
                .build();
    }

    private static ChatModelOptions options(AiCredential credential, String purpose, boolean jsonOutput,
                                            ChatModelListener trace) {
        return new ChatModelOptions(credential.apiKey(), credential.modelName(), purpose,
                thinkingFor(purpose, credential.thinkingEffort()), jsonOutput, trace == null ? List.of() : List.of(trace));
    }

    /**
     * 聊天、提示、压缩上下文按用户选的思考强度；提交后的反应要快，不思考；看答案一直思考，用户关了思考时用 high
     */
    static ThinkingEffort thinkingFor(String purpose, ThinkingEffort chosen) {
        return switch (purpose) {
            case CompanionPurpose.REACTION -> ThinkingEffort.NONE;
            case CompanionPurpose.SOLUTION -> chosen.enabled() ? chosen : ThinkingEffort.HIGH;
            default -> chosen;
        };
    }
}
