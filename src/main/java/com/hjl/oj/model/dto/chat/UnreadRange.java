package com.hjl.oj.model.dto.chat;

import lombok.Value;

/**
 * 数未读的一个范围：这个会话里 id 大于 afterId 的（我读到、删除到的位置）（ChatMessageMapper.selectUnreadCounts）
 */
@Value
public class UnreadRange {

    long conversationId;

    long afterId;
}
