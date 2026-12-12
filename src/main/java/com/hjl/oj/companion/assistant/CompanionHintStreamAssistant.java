package com.hjl.oj.companion.assistant;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;
import dev.langchain4j.service.output.ServiceOutputParser;

/**
 * 流式的分级提示：模型照样输出 HintAnswer 的 JSON（JSON 模式），边出边把 message 推给页面
 * （{@link com.hjl.oj.companion.stream.JsonFieldStreamer}），结束后整段解析。框架不会替流式调用加 JSON 格式说明，
 * 由调用方加在用户消息后面（{@link #FORMAT}），和一次性的 {@link CompanionHintAssistant} 拿到的一字不差。
 * 不挂会话记忆，也没有输出护栏（已经显示出去的字没法让模型重答），不合格的部分由调用方降级处理。
 */
public interface CompanionHintStreamAssistant {

    /**
     * 框架给 {@code Result<HintAnswer>} 加的那段 JSON 格式说明
     */
    String FORMAT = new ServiceOutputParser().outputFormatInstructions(HintAnswer.class);

    @SystemMessage("{{systemPrompt}}")
    @UserMessage("{{message}}")
    TokenStream hint(@V("systemPrompt") String systemPrompt, @V("message") String message);
}
