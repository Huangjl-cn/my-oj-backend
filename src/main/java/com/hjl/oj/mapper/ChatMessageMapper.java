package com.hjl.oj.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hjl.oj.model.dto.chat.ConversationUnreadRow;
import com.hjl.oj.model.dto.chat.UnreadRange;
import com.hjl.oj.model.entity.ChatMessage;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

public interface ChatMessageMapper extends BaseMapper<ChatMessage> {

    /**
     * 这些范围里我的未读条数：对方发的、没撤回的；每个会话按自己的范围（id 大于我读到、删除到的位置）数，
     * 走 (conversationId, id) 索引只读未读的那几行。没有未读的会话不返回；ranges 不能为空
     */
    List<ConversationUnreadRow> selectUnreadCounts(@Param("userId") long userId,
                                                   @Param("ranges") Collection<UnreadRange> ranges);
}
