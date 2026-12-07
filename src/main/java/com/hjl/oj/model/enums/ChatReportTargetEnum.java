package com.hjl.oj.model.enums;

import lombok.Getter;

import java.util.Arrays;

/**
 * 举报的对象（chat_report）
 */
@Getter
public enum ChatReportTargetEnum {

    MESSAGE("message", "消息"),
    /**
     * 一个人的资料：昵称、头像、简介
     */
    USER("user", "资料");

    private final String value;

    private final String text;

    ChatReportTargetEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public static ChatReportTargetEnum of(String value) {
        return Arrays.stream(values()).filter(item -> item.value.equals(value)).findFirst().orElse(null);
    }
}
