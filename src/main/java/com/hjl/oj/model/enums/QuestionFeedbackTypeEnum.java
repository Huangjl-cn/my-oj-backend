package com.hjl.oj.model.enums;

import lombok.Getter;

import java.util.Arrays;

/**
 * 题目反馈的类型（question_feedback.type）
 */
@Getter
public enum QuestionFeedbackTypeEnum {

    STATEMENT("statement", "题面"),

    CASE("case", "用例"),

    STARTER("starter", "初始代码"),

    SOLUTION("solution", "题解"),

    OTHER("other", "其他");

    private final String value;

    private final String text;

    QuestionFeedbackTypeEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public static QuestionFeedbackTypeEnum of(String value) {
        return Arrays.stream(values()).filter(item -> item.value.equals(value)).findFirst().orElse(null);
    }
}
