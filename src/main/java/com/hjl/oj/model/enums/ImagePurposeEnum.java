package com.hjl.oj.model.enums;

import lombok.Getter;

/**
 * 图片的用途，也是引用它的内容类型（image.purpose、image_ref.refType）。
 * 存储里的文件名第二段就是它：pub/question/…、check/note/…
 */
@Getter
public enum ImagePurposeEnum {

    /**
     * 题面、题解里的图。管理员传的读取不检查，其他人传的跟着题目能不能看走
     */
    QUESTION("question"),

    /**
     * 笔记里的图，跟着笔记能不能看走（现在只有作者能看）
     */
    NOTE("note"),

    /**
     * 头像，读取不检查
     */
    AVATAR("avatar"),

    /**
     * 题目反馈的截图，只有反馈的人和管理员能看
     */
    FEEDBACK("feedback"),

    /**
     * 聊天里发的图，会话里的两个人能看，发出 30 天后过期（见 ChatImages）；不算进图片空间
     */
    CHAT("chat");

    private final String value;

    ImagePurposeEnum(String value) {
        this.value = value;
    }

    /**
     * 按取值找，找不到返回 null
     */
    public static ImagePurposeEnum of(String value) {
        for (ImagePurposeEnum purpose : values()) {
            if (purpose.value.equals(value)) {
                return purpose;
            }
        }
        return null;
    }
}
