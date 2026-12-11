package com.hjl.oj.model.dto.chat;

import lombok.Data;

/**
 * 一个会话里我的未读条数（ChatMessageMapper.selectUnreadCounts，没有未读的会话不返回）
 */
@Data
public class ConversationUnreadRow {

    private Long conversationId;

    private Long unread;
}
