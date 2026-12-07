package com.hjl.oj.model.dto.ai;

import com.hjl.oj.ai.key.AiCredential;
import com.hjl.oj.model.dto.chat.ChatSendRequest;
import com.hjl.oj.model.dto.companion.CodeQuote;
import com.hjl.oj.model.dto.companion.CodeSnapshot;
import com.hjl.oj.model.dto.companion.CompanionChatRequest;
import com.hjl.oj.model.entity.ChatMessage;
import com.hjl.oj.model.entity.UserAiSetting;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LogInterceptor 会以 INFO 级别打印接口入参的 toString：API Key 不能进日志，用户代码和对话内容也不进日志。
 */
class SensitiveToStringTest {

    @Test
    void saveRequestHidesApiKey() {
        AiSettingSaveRequest request = new AiSettingSaveRequest();
        request.setApiKey("sk-very-secret");
        request.setModel("deepseek-flash");

        assertFalse(request.toString().contains("sk-very-secret"));
        assertTrue(request.toString().contains("deepseek-flash"));
    }

    @Test
    void settingEntityAndCredentialHideKey() {
        UserAiSetting setting = new UserAiSetting();
        setting.setEncryptedKey("v1:ciphertext");
        setting.setKeyHint("****cret");

        assertFalse(setting.toString().contains("v1:ciphertext"));
        assertFalse(new AiCredential("sk-very-secret", "deepseek-flash").toString().contains("sk-very-secret"));
    }

    @Test
    void chatRequestHidesMessageAndCode() {
        CodeSnapshot snapshot = new CodeSnapshot();
        snapshot.setCode("int secretAlgorithm = 42;");
        snapshot.setLanguage("java");
        CodeQuote quote = new CodeQuote();
        quote.setStartLine(1);
        quote.setEndLine(1);
        quote.setCode("secretQuote");
        CompanionChatRequest request = new CompanionChatRequest();
        request.setConversationId(3L);
        request.setMessage("我的私人问题");
        request.setQuote(quote);
        request.setSnapshot(snapshot);

        assertFalse(request.toString().contains("我的私人问题"));
        assertFalse(request.toString().contains("secretQuote"));
        assertFalse(request.toString().contains("secretAlgorithm"));
        assertTrue(request.toString().contains("java"));
    }

    @Test
    void chatMessagesStayOutOfTheLog() {
        ChatSendRequest request = new ChatSendRequest();
        request.setConversationId(3L);
        request.setContent("只给好友看的话");
        ChatMessage message = new ChatMessage();
        message.setContent("只给好友看的话");

        assertFalse(request.toString().contains("只给好友看的话"));
        assertTrue(request.toString().contains("3"));
        assertFalse(message.toString().contains("只给好友看的话"));
    }
}
