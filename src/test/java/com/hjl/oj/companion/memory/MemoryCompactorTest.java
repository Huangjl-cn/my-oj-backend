package com.hjl.oj.companion.memory;

import com.hjl.oj.companion.assistant.CompanionCompactionAssistant;
import com.hjl.oj.companion.prompt.CompanionPrompts;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.service.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MemoryCompactorTest {

    private static final ConversationMemoryId MEMORY_ID = new ConversationMemoryId(3L);

    private MysqlChatMemoryStore store;

    private CompanionPrompts prompts;

    private MemoryCompactor compactor;

    private final List<String> compactionInputs = new ArrayList<>();

    private final CompanionCompactionAssistant assistant = (systemPrompt, message) -> {
        compactionInputs.add(message);
        return Result.<String>builder().content("## 解题进展\n用户在尝试哈希表").build();
    };

    @BeforeEach
    void setUp() {
        store = mock(MysqlChatMemoryStore.class);
        prompts = mock(CompanionPrompts.class);
        when(prompts.compactionMessage(any(), anyString())).thenAnswer(invocation ->
                "PREVIOUS=" + invocation.getArgument(0) + "\nTRANSCRIPT=" + invocation.getArgument(1));
        compactor = new MemoryCompactor(prompts);
    }

    @Test
    void keepsRecentRoundsAndToolPairsIntact() {
        ToolExecutionRequest toolRequest = ToolExecutionRequest.builder().id("t1").name("listMySubmissions").arguments("{}").build();
        List<ChatMessage> messages = List.of(
                SystemMessage.from("系统"),
                user("第一轮问题"), AiMessage.from("第一轮回答"),
                user("第二轮问题"), AiMessage.from(List.of(toolRequest)),
                ToolExecutionResultMessage.from(toolRequest, "提交记录"), AiMessage.from("第二轮回答"),
                user("第三轮问题"), AiMessage.from("第三轮回答"));
        when(store.getMessages(MEMORY_ID)).thenReturn(messages);

        Optional<MemoryCompactor.CompactionResult> result =
                compactor.compact(store, MEMORY_ID, assistant, "系统", 2, 1, since("第一轮问题", "第二轮问题"));

        assertTrue(result.isPresent());
        assertEquals(1, result.get().compactedRounds());
        assertEquals(2, result.get().keptRounds());
        ArgumentCaptor<List<ChatMessage>> saved = captureSaved();
        List<ChatMessage> compacted = saved.getValue();
        assertTrue(MemoryCompactor.isNote(compacted.get(0)));
        assertEquals(MemoryCompactor.NOTE_ACK, ((AiMessage) compacted.get(1)).text());
        // 第二轮（含工具调用与结果）原样保留
        assertEquals(2 + 6, compacted.size());
        assertInstanceOf(ToolExecutionResultMessage.class, compacted.get(4));
        assertTrue(compactionInputs.get(0).contains("第一轮问题"));
        assertTrue(!compactionInputs.get(0).contains("第三轮问题"));
    }

    @Test
    void noteKeepsUserQuestionsVerbatim() {
        when(store.getMessages(MEMORY_ID)).thenReturn(List.of(user("问题一"), AiMessage.from("答一"),
                user("问题二"), AiMessage.from("答二")));

        String note = compactor.compact(store, MEMORY_ID, assistant, "系统", 1, 1, since("问题一", "问题二"))
                .orElseThrow().note();

        assertTrue(note.contains("## 解题进展"));
        assertTrue(note.endsWith("## 用户问过的问题（原文）\n1. 问题一\n2. 问题二"));
    }

    @Test
    void keepsEveryQuestionSinceLastCompactionInFull() {
        when(store.getMessages(MEMORY_ID)).thenReturn(List.of(user("问题一"), AiMessage.from("答一"),
                user("问题二"), AiMessage.from("答二")));
        List<String> asked = new ArrayList<>();
        for (int i = 0; i < 80; i++) {
            asked.add("第 " + i + " 个问题" + "很长".repeat(400) + "\n第二行 " + i);
        }

        String note = compactor.compact(store, MEMORY_ID, assistant, "系统", 1, 1,
                new UserQuestions(List.of(), asked)).orElseThrow().note();

        // 不截断、不限条数，换行保留（后面的行缩进到编号后面）
        for (int i = 0; i < 80; i++) {
            String number = (i + 1) + ". ";
            assertTrue(note.contains(number + asked.get(i).replace("\n", "\n" + " ".repeat(number.length()))));
        }
        assertFalse(note.contains("更早的"));
    }

    @Test
    void earlierQuestionsFillUpToLimitFromTheLatest() {
        when(store.getMessages(MEMORY_ID)).thenReturn(List.of(user("问题一"), AiMessage.from("答一"),
                user("问题二"), AiMessage.from("答二")));
        // 每个正好 1000 字：上限 2 万字放得下最近的 20 个
        List<String> earlier = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            earlier.add(String.format("早先%02d", i) + "x".repeat(996));
        }

        String note = compactor.compact(store, MEMORY_ID, assistant, "系统", 1, 1,
                new UserQuestions(earlier, List.of("这次的问题"))).orElseThrow().note();

        assertEquals(20_000, MemoryCompactor.EARLIER_QUESTIONS_CHARS);
        assertTrue(note.contains("（更早的 10 个问题见上面的笔记）"));
        assertFalse(note.contains("早先09x"));
        assertTrue(note.contains("\n1. 早先10x"));
        assertTrue(note.endsWith("21. 这次的问题"));
    }

    @Test
    void questionsListedInOldNoteAreNotSentToModel() {
        when(store.getMessages(MEMORY_ID)).thenReturn(List.of(
                UserMessage.from(MemoryCompactor.NOTE_PREFIX + "旧笔记内容\n\n## 用户问过的问题（原文）\n- 旧问题"),
                AiMessage.from(MemoryCompactor.NOTE_ACK),
                user("新问题"), AiMessage.from("新回答"),
                user("最新问题"), AiMessage.from("最新回答")));

        String note = compactor.compact(store, MEMORY_ID, assistant, "系统", 1, 1,
                new UserQuestions(List.of("旧问题"), List.of("新问题", "最新问题"))).orElseThrow().note();

        assertTrue(compactionInputs.get(0).contains("PREVIOUS=旧笔记内容\nTRANSCRIPT="));
        assertFalse(compactionInputs.get(0).contains("旧问题"));
        assertTrue(note.endsWith("## 用户问过的问题（原文）\n1. 旧问题\n2. 新问题\n3. 最新问题"));
    }

    @Test
    void dropsQuestionSectionTheModelWroteItself() {
        CompanionCompactionAssistant copying = (systemPrompt, message) -> Result.<String>builder()
                .content("## 解题进展\n哈希表\n\n## 用户问过的问题（原文）\n- 模型抄的").build();
        when(store.getMessages(MEMORY_ID)).thenReturn(List.of(user("问题一"), AiMessage.from("答一"),
                user("问题二"), AiMessage.from("答二")));

        String note = compactor.compact(store, MEMORY_ID, copying, "系统", 1, 1, since("问题一"))
                .orElseThrow().note();

        assertEquals("## 解题进展\n哈希表\n\n## 用户问过的问题（原文）\n1. 问题一", note);
    }

    @Test
    void mergesPreviousNoteOnSecondCompaction() {
        when(store.getMessages(MEMORY_ID)).thenReturn(List.of(
                UserMessage.from(MemoryCompactor.NOTE_PREFIX + "旧笔记内容"), AiMessage.from(MemoryCompactor.NOTE_ACK),
                user("新问题"), AiMessage.from("新回答"),
                user("最新问题"), AiMessage.from("最新回答")));

        compactor.compact(store, MEMORY_ID, assistant, "系统", 1, 1, UserQuestions.none());

        assertTrue(compactionInputs.get(0).contains("PREVIOUS=旧笔记内容"));
        assertTrue(compactionInputs.get(0).contains("新问题"));
    }

    @Test
    void doesNothingWithoutHistory() {
        when(store.getMessages(MEMORY_ID)).thenReturn(List.of(SystemMessage.from("系统")));

        assertTrue(compactor.compact(store, MEMORY_ID, assistant, "系统", 4, 1, UserQuestions.none()).isEmpty());
        verify(store, never()).updateMessages(eq(MEMORY_ID), any());
    }

    @Test
    void reportsProgressOncePerChunk() {
        String longAnswer = "很长的回答".repeat(MemoryCompactor.CHUNK_CHARS / 5 + 10);
        when(store.getMessages(MEMORY_ID)).thenReturn(List.of(user("问题一"), AiMessage.from(longAnswer),
                user("问题二"), AiMessage.from("答二")));
        List<String> progress = new ArrayList<>();

        compactor.compact(store, MEMORY_ID, assistant, "系统", 1, 1, since("问题一"),
                (done, total) -> progress.add(done + "/" + total));

        // 第一轮超过一段的长度，分两段整理：开始时报一次，每段整理完报一次
        assertEquals(List.of("0/2", "1/2", "2/2"), progress);
        assertEquals(2, compactionInputs.size());
    }

    @Test
    void splitsVeryLongTranscriptIntoChunks() {
        assertEquals(3, MemoryCompactor.chunks("x".repeat(MemoryCompactor.CHUNK_CHARS * 2 + 1)).size());
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptor<List<ChatMessage>> captureSaved() {
        ArgumentCaptor<List<ChatMessage>> captor = ArgumentCaptor.forClass(List.class);
        verify(store).updateMessages(eq(MEMORY_ID), captor.capture());
        return captor;
    }

    private static UserQuestions since(String... questions) {
        return new UserQuestions(List.of(), List.of(questions));
    }

    private static UserMessage user(String said) {
        return UserMessage.from("【场景】用户在聊天\n\n【用户当前代码】\n```\n1| code\n```\n\n【用户说】\n" + said);
    }
}
