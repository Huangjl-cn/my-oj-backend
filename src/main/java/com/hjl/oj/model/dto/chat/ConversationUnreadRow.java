package com.hjl.oj.model.dto.chat;

import lombok.Data;

/**
 * 一个会话里我的未读条数（ChatMessageMapper.selectUnreadCounts）
 */
@Data
public class ConversationUnreadRow {

    private Long conversationId;

    private Long unread;
}
