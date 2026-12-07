package com.hjl.oj.model.enums;

import lombok.Getter;

/**
 * 聊天里能分享的卡片（chat_message.cardType）
 */
@Getter
public enum ChatCardTypeEnum {

    QUESTION("question", false),
    /**
     * 题解：卡片上不显示内容，点开先确认
     */
    SOLUTION("solution", false),
    SUBMISSION("submission", false),
    /**
     * 笔记、题单要给对方开只读权限，只能发给好友
     */
    NOTE("note", true),
    LIST("list", true),
    /**
     * 战绩：分享那一刻的数字，存在快照里
     */
    STATS("stats", false);

    private final String value;

    /**
     * 要开权限（只能发给好友）
     */
    private final boolean grantsAccess;

    ChatCardTypeEnum(String value, boolean grantsAccess) {
        this.value = value;
        this.grantsAccess = grantsAccess;
    }

    public static ChatCardTypeEnum of(String value) {
        for (ChatCardTypeEnum type : values()) {
            if (type.value.equals(value)) {
                return type;
            }
        }
        return null;
    }
}
