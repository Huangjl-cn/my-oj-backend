package com.hjl.oj.companion.memory;

import com.hjl.oj.companion.assistant.CompanionCompactionAssistant;
import com.hjl.oj.companion.prompt.CompanionPrompts;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ChatMessageSerializer;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 记忆压缩，做法参照 Claude Code：较早的对话整理成分节的解题笔记，用户的提问原文保留，最近几轮原样保留。
 *
 * <p>压缩后的记忆 = [笔记（用户消息）, 确认（陪练消息）] + 最近几轮。再次压缩时用"旧笔记 + 新一段对话"合并出新笔记；
 * 待整理的内容超过单次处理上限时分段滚动压缩，因此不管历史多长都能跑完。系统消息不保存，下一次调用时由 AI Service 重新加上。
 */
@Component
public class MemoryCompactor {

    static final String NOTE_PREFIX = "【之前对话的整理笔记】\n以下笔记代替了更早的原始对话：\n\n";

    static final String NOTE_ACK = "好的，我记住了之前的进展。";

    /**
     * 单次压缩调用最多处理的对话字符数，超过时分段
     */
    static final int CHUNK_CHARS = 200_000;

    static final int MAX_QUESTION_CHARS = 300;

    static final int MAX_QUESTIONS = 50;

    private final CompanionPrompts companionPrompts;

    public MemoryCompactor(CompanionPrompts companionPrompts) {
        this.companionPrompts = companionPrompts;
    }

    /**
     * @param memory           这一轮的记忆（读写都经过它，由调用方在这一轮结束时写回库里）
     * @param keepRecentRounds 原样保留的最近轮数；历史不足时至少留下最后一轮
     * @param minFoldRounds    至少有这么多轮可以整理才整理：自动压缩时等于 keepRecentRounds，最近几轮本身就很长时
     *                         不会每轮都压缩一次（每次压缩都要多调用一次模型）；手动压缩时为 1
     * @param userQuestions    用户在本题问过的问题（原文，按时间正序），写进笔记
     * @return 没有可整理的内容（或不到 minFoldRounds 轮）时返回空
     */
    public Optional<CompactionResult> compact(ChatMemoryStore memory, ConversationMemoryId memoryId,
                                              CompanionCompactionAssistant assistant, String systemPrompt,
                                              int keepRecentRounds, int minFoldRounds, List<String> userQuestions) {
        Rounds split = split(memory.getMessages(memoryId));
        List<List<ChatMessage>> rounds = split.rounds();
        int keep = keepOf(rounds, keepRecentRounds);
        if (keep < 0 || rounds.size() - keep < Math.max(1, minFoldRounds)) {
            return Optional.empty();
        }
        List<ChatMessage> older = rounds.subList(0, rounds.size() - keep).stream().flatMap(List::stream).toList();
        List<ChatMessage> recent = rounds.subList(rounds.size() - keep, rounds.size()).stream().flatMap(List::stream).toList();
        if (older.isEmpty()) {
            return Optional.empty();
        }

        String note = split.previousNote();
        for (String chunk : chunks(MemoryTranscript.render(older, Integer.MAX_VALUE))) {
            note = assistant.compact(systemPrompt, companionPrompts.compactionMessage(note, chunk)).content();
        }
        String fullNote = withUserQuestions(note == null ? "" : note.strip(), userQuestions);

        List<ChatMessage> compacted = new ArrayList<>();
        compacted.add(UserMessage.from(NOTE_PREFIX + fullNote));
        compacted.add(AiMessage.from(NOTE_ACK));
        compacted.addAll(recent);
        memory.updateMessages(memoryId, compacted);
        int estimatedTokens = (systemPrompt.length() + ChatMessageSerializer.messagesToJson(compacted).length()) / 2;
        return Optional.of(new CompactionResult(fullNote, rounds.size() - keep, keep, estimatedTokens));
    }

    /**
     * 有没有至少 minFoldRounds 轮可以整理（不调用模型，先看一眼再决定要不要记一轮轨迹）
     */
    public static boolean hasEnoughToFold(List<ChatMessage> messages, int keepRecentRounds, int minFoldRounds) {
        List<List<ChatMessage>> rounds = split(messages).rounds();
        int keep = keepOf(rounds, keepRecentRounds);
        return keep >= 0 && rounds.size() - keep >= Math.max(1, minFoldRounds);
    }

    /**
     * 原样保留几轮：历史不足时至少留下最后一轮（没有轮时为 -1）
     */
    private static int keepOf(List<List<ChatMessage>> rounds, int keepRecentRounds) {
        return Math.min(keepRecentRounds, rounds.size() - 1);
    }

    /**
     * 把记忆分成上次的笔记和一轮轮对话（一轮从一条用户消息开始），系统消息不算
     */
    private static Rounds split(List<ChatMessage> messages) {
        String previousNote = null;
        List<List<ChatMessage>> rounds = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            ChatMessage message = messages.get(i);
            if (message instanceof SystemMessage) {
                continue;
            }
            if (i <= 1 && isNote(message)) {
                previousNote = ((UserMessage) message).singleText().substring(NOTE_PREFIX.length());
                if (i + 1 < messages.size() && messages.get(i + 1) instanceof AiMessage) {
                    i++;
                }
                continue;
            }
            if (message instanceof UserMessage || rounds.isEmpty()) {
                rounds.add(new ArrayList<>());
            }
            rounds.get(rounds.size() - 1).add(message);
        }
        return new Rounds(previousNote, rounds);
    }

    private record Rounds(String previousNote, List<List<ChatMessage>> rounds) {
    }

    static boolean isNote(ChatMessage message) {
        return message instanceof UserMessage userMessage && userMessage.hasSingleText()
                && userMessage.singleText().startsWith(NOTE_PREFIX);
    }

    static List<String> chunks(String transcript) {
        List<String> chunks = new ArrayList<>();
        for (int start = 0; start < transcript.length(); start += CHUNK_CHARS) {
            chunks.add(transcript.substring(start, Math.min(transcript.length(), start + CHUNK_CHARS)));
        }
        return chunks;
    }

    static String withUserQuestions(String note, List<String> userQuestions) {
        StringBuilder text = new StringBuilder(note);
        if (!userQuestions.isEmpty()) {
            text.append("\n\n## 用户问过的问题（原文）\n");
            List<String> latest = userQuestions.subList(Math.max(0, userQuestions.size() - MAX_QUESTIONS), userQuestions.size());
            for (String question : latest) {
                String trimmed = question.strip();
                if (trimmed.length() > MAX_QUESTION_CHARS) {
                    trimmed = trimmed.substring(0, MAX_QUESTION_CHARS) + "……";
                }
                text.append("- ").append(trimmed.replace("\n", " ")).append("\n");
            }
        }
        return text.toString().strip();
    }

    /**
     * @param note             整理后的笔记全文
     * @param compactedRounds  被整理掉的轮数
     * @param keptRounds       原样保留的轮数
     * @param estimatedTokens  压缩后上下文的粗略 token 数（下一次调用后以模型返回的实际值为准）
     */
    public record CompactionResult(String note, int compactedRounds, int keptRounds, int estimatedTokens) {
    }
}
