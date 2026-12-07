package com.hjl.oj.model.enums;

import lombok.Getter;

/**
 * 举报的状态（chat_report.status）
 */
@Getter
public enum ChatReportStatusEnum {

    PENDING(0),
    HANDLED(1),
    REJECTED(2);

    private final int value;

    ChatReportStatusEnum(int value) {
        this.value = value;
    }
}
