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
    SYSTEM("system"),
    /**
     * 分享卡片（题目、题解、提交、笔记、题单、战绩），见 ChatCardTypeEnum
     */
    CARD("card"),
    /**
     * OJ 表情（AC、orz……），content 是表情的标识，见 ChatStickers
     */
    STICKER("sticker"),
    /**
     * 图片，content 是地址和宽高（JSON），见 ChatImages
     */
    IMAGE("image");

    private final String value;

    ChatMessageTypeEnum(String value) {
        this.value = value;
    }
}
