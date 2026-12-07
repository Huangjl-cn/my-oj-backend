package com.hjl.oj.model.enums;

import lombok.Getter;

/**
 * 谁能给我发消息（user.messagePermission）
 */
@Getter
public enum MessagePermissionEnum {

    /**
     * 所有人：陌生人可以先发一条，我回复了才能接着聊
     */
    ALL("all"),
    /**
     * 只有好友
     */
    FRIENDS("friends");

    private final String value;

    MessagePermissionEnum(String value) {
        this.value = value;
    }

    /**
     * 没设过（旧数据）或认不出来的都当作「所有人」
     */
    public static MessagePermissionEnum of(String value) {
        return FRIENDS.value.equals(value) ? FRIENDS : ALL;
    }

    public static boolean isValid(String value) {
        return ALL.value.equals(value) || FRIENDS.value.equals(value);
    }
}
