package com.hjl.oj.ai.key;

import com.hjl.oj.ai.model.ThinkingEffort;

/**
 * 一次调用要用的凭证和用户的模型设置：解密后的用户 API Key、模型名、思考强度。只在内存中短暂存在，不落盘、不进日志。
 *
 * @param apiKey         解密后的 Key；模拟模式下为 null
 * @param modelName      模型名
 * @param thinkingEffort 用户选的思考强度
 */
public record AiCredential(String apiKey, String modelName, ThinkingEffort thinkingEffort) {

    public AiCredential {
        thinkingEffort = thinkingEffort == null ? ThinkingEffort.DEFAULT : thinkingEffort;
    }

    public AiCredential(String apiKey, String modelName) {
        this(apiKey, modelName, ThinkingEffort.DEFAULT);
    }

    @Override
    public String toString() {
        return "AiCredential[apiKey=***, modelName=" + modelName + ", thinkingEffort=" + thinkingEffort + "]";
    }
}
