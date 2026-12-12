package com.hjl.oj.ai.model;

import com.hjl.oj.ai.config.AiProperties;
import com.hjl.oj.ai.listener.UsageLoggingListener;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * DeepSeek 模型：走 OpenAI 兼容接口。
 *
 * <p>DeepSeek 专有的思考模式开关 {@code thinking.type} 通过 customParameters 放进请求体，强度走 {@code reasoning_effort}；
 * 开启思考时解析 {@code reasoning_content} 到 AiMessage#thinking()，并在之后的请求里把它原样回传
 * （带工具的请求要求回传之前每一轮的思考内容，否则返回 400）。
 */
public class DeepSeekChatModelProvider implements ChatModelProvider {

    private static final String JSON_OBJECT = "json_object";

    /**
     * DeepSeek 返回、也要求回传思考内容的字段
     */
    private static final String REASONING_FIELD = "reasoning_content";

    /**
     * 连 DeepSeek 的超时；整个回答的时长另由 ai.deepseek.timeout 管
     */
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

    private final AiProperties.DeepSeek properties;

    /**
     * 所有模型共用的 HttpClient（见 {@link SharedHttpClientBuilder}）。用 HTTP/1.1：同时进行的回答各占一条连接，
     * 用完的连接留着给下一次，不把所有人的流挤在一条 HTTP/2 连接上
     */
    private final HttpClient httpClient;

    public DeepSeekChatModelProvider(AiProperties.DeepSeek properties) {
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
    }

    HttpClient httpClient() {
        return httpClient;
    }

    @Override
    public ChatModel chatModel(ChatModelOptions options) {
        OpenAiChatModel.OpenAiChatModelBuilder builder = OpenAiChatModel.builder()
                .httpClientBuilder(new SharedHttpClientBuilder(httpClient))
                .baseUrl(properties.getBaseUrl())
                .apiKey(options.apiKey())
                .modelName(options.modelName())
                .timeout(properties.getTimeout())
                .maxRetries(1)
                .customParameters(thinkingParameter(options.thinking()))
                .returnThinking(options.thinking())
                .sendThinking(options.thinking(), REASONING_FIELD)
                .listeners(listeners(options));
        if (options.thinking()) {
            builder.reasoningEffort(options.thinkingEffort().getValue());
        }
        if (options.jsonOutput()) {
            builder.responseFormat(JSON_OBJECT);
        }
        return builder.build();
    }

    @Override
    public StreamingChatModel streamingChatModel(ChatModelOptions options) {
        OpenAiStreamingChatModel.OpenAiStreamingChatModelBuilder builder = OpenAiStreamingChatModel.builder()
                .httpClientBuilder(new SharedHttpClientBuilder(httpClient))
                .baseUrl(properties.getBaseUrl())
                .apiKey(options.apiKey())
                .modelName(options.modelName())
                .timeout(properties.getTimeout())
                .accumulateToolCallId(false)
                .customParameters(thinkingParameter(options.thinking()))
                .returnThinking(options.thinking())
                .sendThinking(options.thinking(), REASONING_FIELD)
                .listeners(listeners(options));
        if (options.thinking()) {
            builder.reasoningEffort(options.thinkingEffort().getValue());
        }
        if (options.jsonOutput()) {
            builder.responseFormat(JSON_OBJECT);
        }
        return builder.build();
    }

    /**
     * 先记用量日志，再执行这一次调用额外的监听器
     */
    private static List<ChatModelListener> listeners(ChatModelOptions options) {
        List<ChatModelListener> listeners = new ArrayList<>();
        listeners.add(new UsageLoggingListener(options.purpose()));
        listeners.addAll(options.listeners());
        return listeners;
    }

    private static Map<String, Object> thinkingParameter(boolean thinking) {
        return Map.of("thinking", Map.of("type", thinking ? "enabled" : "disabled"));
    }
}
