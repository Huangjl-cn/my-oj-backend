package com.hjl.oj.companion.memory;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;

import java.util.ArrayList;
import java.util.List;

/**
 * 一轮（一次聊天、提示、看答案、压缩上下文）里的对话记忆：第一次用到时从库里读一次，之后的读写都在内存里，
 * 这一轮结束时 {@link #flush()} 写一次。
 *
 * <p>LangChain4j 的 MessageWindowChatMemory 每加一条消息都要整份读一次、整份写一次，带工具调用的一轮要读写十几次，
 * 记忆又是整段对话的 JSON。同一用户同一时间只有一个 AI 调用（AiCallGuard），这一轮之外没人写这份记忆，
 * 留到最后写一次不会盖掉别人的修改；提交后反应只读记忆，读到的是这一轮之前的。
 *
 * <p>回调可能在不同线程上（流式回答），方法都加了锁。
 */
public class TurnMemory implements ChatMemoryStore {

    private final ChatMemoryStore store;

    private final ConversationMemoryId id;

    /**
     * 还没读过时为 null
     */
    private List<ChatMessage> messages;

    private boolean dirty;

    public TurnMemory(ChatMemoryStore store, ConversationMemoryId id) {
        this.store = store;
        this.id = id;
    }

    public ConversationMemoryId id() {
        return id;
    }

    /**
     * 现在的记忆（副本）
     */
    public List<ChatMessage> messages() {
        return getMessages(id);
    }

    @Override
    public synchronized List<ChatMessage> getMessages(Object memoryId) {
        check(memoryId);
        if (messages == null) {
            messages = List.copyOf(store.getMessages(id));
        }
        return new ArrayList<>(messages);
    }

    @Override
    public synchronized void updateMessages(Object memoryId, List<ChatMessage> updated) {
        check(memoryId);
        messages = List.copyOf(updated);
        dirty = true;
    }

    @Override
    public synchronized void deleteMessages(Object memoryId) {
        check(memoryId);
        store.deleteMessages(id);
        messages = List.of();
        dirty = false;
    }

    /**
     * 这一轮改过记忆就写回库里；可以重复调用
     */
    public synchronized void flush() {
        if (dirty) {
            store.updateMessages(id, messages);
            dirty = false;
        }
    }

    private void check(Object memoryId) {
        if (!id.equals(memoryId)) {
            throw new IllegalArgumentException("不是这一轮的记忆：" + memoryId);
        }
    }
}
