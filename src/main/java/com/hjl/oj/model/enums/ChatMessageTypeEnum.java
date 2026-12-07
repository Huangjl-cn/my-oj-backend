package com.hjl.oj.model.enums;

import lombok.Getter;

/**
 * 聊天消息的类型（chat_message.type）
 */
@Getter
public enum ChatMessageTypeEnum {

    TEXT("text"),
    /**
     * 系统提示，例如「你们已经是好友了」，显示在中间
     */
    SYSTEM("system");

    private final String value;

    ChatMessageTypeEnum(String value) {
        this.value = value;
    }
}
