package com.hjl.oj.model.enums;

import lombok.Getter;

import java.util.Arrays;

/**
 * 题目反馈的状态（question_feedback.status）
 */
@Getter
public enum QuestionFeedbackStatusEnum {

    PENDING(0),

    /**
     * 改好了
     */
    FIXED(1),

    /**
     * 看过了，不用改
     */
    DECLINED(2);

    private final int value;

    QuestionFeedbackStatusEnum(int value) {
        this.value = value;
    }

    public static QuestionFeedbackStatusEnum of(Integer value) {
        return value == null ? null
                : Arrays.stream(values()).filter(item -> item.value == value).findFirst().orElse(null);
    }
}
