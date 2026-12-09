package com.hjl.oj.model.enums;

import lombok.Getter;

/**
 * 通知的种类（notification.type）
 */
@Getter
public enum NotificationTypeEnum {

    /**
     * 我反馈的题目问题处理了
     */
    FEEDBACK("feedback"),

    /**
     * 我的举报处理了
     */
    REPORT("report"),

    /**
     * 我出的题审核了
     */
    REVIEW("review");

    private final String value;

    NotificationTypeEnum(String value) {
        this.value = value;
    }
}
