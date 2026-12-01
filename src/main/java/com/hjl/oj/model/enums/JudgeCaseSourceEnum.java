package com.hjl.oj.model.enums;

import lombok.Getter;

/**
 * 用例的输入、预期输出是怎么来的
 */
@Getter
public enum JudgeCaseSourceEnum {

    MANUAL("manual"),
    UPLOAD("upload"),
    STANDARD("standard");

    private final String value;

    JudgeCaseSourceEnum(String value) {
        this.value = value;
    }

    public static JudgeCaseSourceEnum getEnumByValue(String value) {
        for (JudgeCaseSourceEnum source : values()) {
            if (source.value.equals(value)) {
                return source;
            }
        }
        return null;
    }
}
