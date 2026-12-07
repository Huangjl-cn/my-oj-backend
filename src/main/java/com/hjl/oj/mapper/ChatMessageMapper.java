package com.hjl.oj.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hjl.oj.model.dto.chat.ConversationUnreadRow;
import com.hjl.oj.model.entity.ChatMessage;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

public interface ChatMessageMapper extends BaseMapper<ChatMessage> {

    /**
     * 这些会话里我的未读条数：对方发的、没撤回的、在我读到的和删除到的位置之后的；没有未读的会话不返回
     */
    List<ConversationUnreadRow> selectUnreadCounts(@Param("userId") long userId,
                                                   @Param("conversationIds") Collection<Long> conversationIds);
}
