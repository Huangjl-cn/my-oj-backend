package com.hjl.oj.service;

import com.hjl.oj.model.entity.ChatMessage;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.ChatCardVO;

import java.util.Collection;
import java.util.Map;

/**
 * 聊天卡片按看的人算：能不能打开、两个人的做题状态、题单里我通过了几道……
 * 按卡片类型批量查，查询次数不随卡片张数增加
 */
public interface ChatCardService {

    /**
     * @param messages 卡片消息（别的消息、撤回的跳过）
     * @return 消息 id → 卡片
     */
    Map<Long, ChatCardVO> resolve(Collection<ChatMessage> messages, User viewer);
}
