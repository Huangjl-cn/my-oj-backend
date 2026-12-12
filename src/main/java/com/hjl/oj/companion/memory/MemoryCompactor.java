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
 *
 * <p>用户的提问不交给模型整理，由这里附在笔记最后（{@link #withUserQuestions}）：上一次压缩以来问的全部原文附上，
 * 不截断、不限条数；更早的在 {@link #EARLIER_QUESTIONS_CHARS} 字以内从最近的往前附，再早的只在笔记里。
 * 旧笔记交给模型之前先去掉这一节，免得模型照抄一遍。
 */
@Component
public class MemoryCompactor {

    static final String NOTE_PREFIX = "【之前对话的整理笔记】\n以下笔记代替了更早的原始对话：\n\n";

    static final String NOTE_ACK = "好的，我记住了之前的进展。";

    /**
     * 单次压缩调用最多处理的对话字符数，超过时分段
     */
    static final int CHUNK_CHARS = 200_000;

    static final String QUESTIONS_HEADING = "## 用户问过的问题（原文）";

    /**
     * 上一次压缩之前问的问题最多附这么多字（上一次压缩以来问的不受限制）：关了自动压缩的长对话也不会让这一节越攒越长
     */
    static final int EARLIER_QUESTIONS_CHARS = 20_000;

    private final CompanionPrompts companionPrompts;

    public MemoryCompactor(CompanionPrompts companionPrompts) {
        this.companionPrompts = companionPrompts;
    }

    /**
     * @param memory           这一轮的记忆（读写都经过它，由调用方在这一轮结束时写回库里）
     * @param keepRecentRounds 原样保留的最近轮数；历史不足时至少留下最后一轮
     * @param minFoldRounds    至少有这么多轮可以整理才整理：自动压缩时等于 keepRecentRounds，最近几轮本身就很长时
     *                         不会每轮都压缩一次（每次压缩都要多调用一次模型）；手动压缩时为 1
     * @param userQuestions    用户在这段对话里问过的问题（原文），附在笔记后面
     * @return 没有可整理的内容（或不到 minFoldRounds 轮）时返回空
     */
    public Optional<CompactionResult> compact(ChatMemoryStore memory, ConversationMemoryId memoryId,
                                              CompanionCompactionAssistant assistant, String systemPrompt,
                                              int keepRecentRounds, int minFoldRounds, UserQuestions userQuestions) {
        return compact(memory, memoryId, assistant, systemPrompt, keepRecentRounds, minFoldRounds, userQuestions,
                CompactionProgress.NONE);
    }

    /**
     * @param progress 开始整理时、每整理完一段时报一次
     */
    public Optional<CompactionResult> compact(ChatMemoryStore memory, ConversationMemoryId memoryId,
                                              CompanionCompactionAssistant assistant, String systemPrompt,
                                              int keepRecentRounds, int minFoldRounds, UserQuestions userQuestions,
                                              CompactionProgress progress) {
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
        List<String> chunks = chunks(MemoryTranscript.render(older, Integer.MAX_VALUE));
        progress.update(0, chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            note = assistant.compact(systemPrompt, companionPrompts.compactionMessage(note, chunks.get(i))).content();
            progress.update(i + 1, chunks.size());
        }
        String fullNote = withUserQuestions(withoutQuestions(note == null ? "" : note), userQuestions);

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
                previousNote = withoutQuestions(((UserMessage) message).singleText().substring(NOTE_PREFIX.length()));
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

    /**
     * 笔记后面附上用户问过的问题：上一次压缩以来的全部原文（保留换行），更早的在字数上限内从最近的往前取
     */
    static String withUserQuestions(String note, UserQuestions questions) {
        List<String> earlier = questions.earlier();
        int from = earlier.size();
        int chars = 0;
        while (from > 0 && chars + earlier.get(from - 1).length() <= EARLIER_QUESTIONS_CHARS) {
            chars += earlier.get(--from).length();
        }
        List<String> listed = new ArrayList<>(earlier.subList(from, earlier.size()));
        listed.addAll(questions.sinceLastCompaction());
        listed.removeIf(String::isBlank);
        if (listed.isEmpty()) {
            return note;
        }
        StringBuilder text = new StringBuilder(note).append("\n\n").append(QUESTIONS_HEADING).append('\n');
        if (from > 0) {
            text.append("（更早的 ").append(from).append(" 个问题见上面的笔记）\n");
        }
        for (int i = 0; i < listed.size(); i++) {
            appendQuestion(text, i + 1, listed.get(i));
        }
        return text.toString().strip();
    }

    /**
     * 编号列表的一项，多行的问题后面几行缩进到编号后面
     */
    private static void appendQuestion(StringBuilder text, int number, String question) {
        String prefix = number + ". ";
        String indent = " ".repeat(prefix.length());
        String[] lines = question.strip().replace("\r\n", "\n").split("\n", -1);
        text.append(prefix).append(lines[0]).append('\n');
        for (int i = 1; i < lines.length; i++) {
            text.append(lines[i].isBlank() ? "" : indent + lines[i]).append('\n');
        }
    }

    /**
     * 去掉笔记最后附的提问（旧笔记、以及模型自己写了这一节的），只留模型整理的部分
     */
    static String withoutQuestions(String note) {
        int at = note.startsWith(QUESTIONS_HEADING) ? 0 : note.indexOf("\n" + QUESTIONS_HEADING);
        return (at < 0 ? note : note.substring(0, at)).strip();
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
