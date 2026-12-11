package com.hjl.oj.companion.memory;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TurnMemoryTest {

    private static final ConversationMemoryId ID = new ConversationMemoryId(3L);

    private final MysqlChatMemoryStore store = mock(MysqlChatMemoryStore.class);

    @Test
    void readsTheStoreOnceAndWritesOnlyWhenFlushed() {
        when(store.getMessages(ID)).thenReturn(List.of(UserMessage.from("上一轮"), AiMessage.from("答")));
        TurnMemory turn = new TurnMemory(store, ID);
        ChatMemory memory = MessageWindowChatMemory.builder().id(ID).maxMessages(100).chatMemoryStore(turn).build();

        memory.add(UserMessage.from("这一轮"));
        memory.messages();
        memory.add(AiMessage.from("回答"));
        memory.messages();

        verify(store, times(1)).getMessages(ID);
        verify(store, never()).updateMessages(any(), any());
        turn.flush();
        turn.flush();
        verify(store, times(1)).updateMessages(eq(ID), eq(List.of(UserMessage.from("上一轮"), AiMessage.from("答"),
                UserMessage.from("这一轮"), AiMessage.from("回答"))));
    }

    @Test
    void nothingIsWrittenWhenTheTurnOnlyRead() {
        when(store.getMessages(ID)).thenReturn(List.of(UserMessage.from("上一轮")));
        TurnMemory turn = new TurnMemory(store, ID);

        List<ChatMessage> copy = turn.messages();
        copy.add(UserMessage.from("改副本不算"));
        turn.flush();

        assertEquals(1, turn.messages().size());
        verify(store, never()).updateMessages(any(), any());
    }

    @Test
    void onlyServesItsOwnConversation() {
        TurnMemory turn = new TurnMemory(store, ID);

        assertThrows(IllegalArgumentException.class, () -> turn.getMessages(new ConversationMemoryId(4L)));
    }
}
