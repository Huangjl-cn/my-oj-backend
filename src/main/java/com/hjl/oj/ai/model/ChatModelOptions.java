package com.hjl.oj.ai.model;

import dev.langchain4j.model.chat.listener.ChatModelListener;

import java.util.List;

/**
 * 创建一次调用所用模型的选项。
 *
 * @param apiKey         用户自己的 API Key（模拟模式下可为空）
 * @param modelName      模型名
 * @param purpose        调用用途，用于日志和模拟回复，如 companion.chat
 * @param thinkingEffort 思考强度，NONE 关掉思考
 * @param jsonOutput     是否要求输出 JSON（DeepSeek 的 json_object 模式）
 * @param listeners      这一次调用额外的监听器（比如记录轨迹），在用量日志之后执行
 */
public record ChatModelOptions(String apiKey, String modelName, String purpose, ThinkingEffort thinkingEffort,
                               boolean jsonOutput, List<ChatModelListener> listeners) {

    public ChatModelOptions {
        thinkingEffort = thinkingEffort == null ? ThinkingEffort.NONE : thinkingEffort;
        listeners = listeners == null ? List.of() : List.copyOf(listeners);
    }

    public ChatModelOptions(String apiKey, String modelName, String purpose, ThinkingEffort thinkingEffort,
                            boolean jsonOutput) {
        this(apiKey, modelName, purpose, thinkingEffort, jsonOutput, List.of());
    }

    /**
     * 是否开启思考模式
     */
    public boolean thinking() {
        return thinkingEffort.enabled();
    }
}
