package com.hjl.oj.model.enums;

import lombok.Getter;

/**
 * 题目的审核状态：普通用户发的题先待审核，管理员通过后才进题库；管理员发的题直接通过
 */
@Getter
public enum QuestionReviewStatusEnum {

    PENDING(0, "待审核"),

    APPROVED(1, "已通过"),

    REJECTED(2, "未通过");

    private final int value;

    private final String text;

    QuestionReviewStatusEnum(int value, String text) {
        this.value = value;
        this.text = text;
    }

    public static boolean isApproved(Integer value) {
        return value != null && value == APPROVED.value;
    }
}
