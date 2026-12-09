package com.hjl.oj.model.enums;

import lombok.Getter;

/**
 * 通知里的结果（notification.result）；页面按 type + result 拼文字
 */
@Getter
public enum NotificationResultEnum {

    /**
     * 反馈：已修复
     */
    FIXED("fixed"),

    /**
     * 反馈：不用改
     */
    DECLINED("declined"),

    /**
     * 举报：已处理（不说怎么处罚的）
     */
    HANDLED("handled"),

    /**
     * 举报：核实后没有违规；审核：没通过
     */
    REJECTED("rejected"),

    /**
     * 审核：通过
     */
    APPROVED("approved"),

    /**
     * 审核：通过以后又被驳回（下架）
     */
    REMOVED("removed");

    private final String value;

    NotificationResultEnum(String value) {
        this.value = value;
    }
}
