package com.hjl.oj.ai.model;

import lombok.Getter;

import java.util.Arrays;
import java.util.Optional;

/**
 * 思考强度，对应 DeepSeek 的 {@code reasoning_effort}：none 关掉思考，low / high / max 打开（越高越慢、越费 token）。
 */
@Getter
public enum ThinkingEffort {

    NONE("none", "不思考"),
    LOW("low", "低"),
    HIGH("high", "高"),
    MAX("max", "最高");

    /**
     * 用户没选过时用这一档
     */
    public static final ThinkingEffort DEFAULT = LOW;

    private final String value;

    private final String text;

    ThinkingEffort(String value, String text) {
        this.value = value;
        this.text = text;
    }

    public boolean enabled() {
        return this != NONE;
    }

    public static Optional<ThinkingEffort> fromValue(String value) {
        return Arrays.stream(values()).filter(effort -> effort.value.equals(value)).findFirst();
    }
}
