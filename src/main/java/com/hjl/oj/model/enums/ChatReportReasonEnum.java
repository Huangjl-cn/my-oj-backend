package com.hjl.oj.model.enums;

import lombok.Getter;

import java.util.Arrays;

/**
 * 举报的原因（chat_report）
 */
@Getter
public enum ChatReportReasonEnum {

    HARASS("harass", "骚扰"),
    AD("ad", "广告"),
    IMPROPER("improper", "不当内容"),
    OTHER("other", "其他");

    private final String value;

    private final String text;

    ChatReportReasonEnum(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public static ChatReportReasonEnum of(String value) {
        return Arrays.stream(values()).filter(item -> item.value.equals(value)).findFirst().orElse(null);
    }
}
