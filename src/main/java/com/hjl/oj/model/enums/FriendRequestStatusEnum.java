package com.hjl.oj.model.enums;

import lombok.Getter;

/**
 * 好友申请的状态（friend_request.status）
 */
@Getter
public enum FriendRequestStatusEnum {

    PENDING(0),
    ACCEPTED(1),
    /**
     * 对方点了「忽略」：不通知申请人，过几天才能再申请
     */
    IGNORED(2),
    /**
     * 过期、删好友、拉黑时收起来的待处理申请
     */
    EXPIRED(3);

    private final int value;

    FriendRequestStatusEnum(int value) {
        this.value = value;
    }
}
