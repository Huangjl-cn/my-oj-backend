package com.hjl.oj.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hjl.oj.model.entity.ImageRef;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Date;
import java.util.List;

/**
 * 图片引用 Mapper
 */
public interface ImageRefMapper extends BaseMapper<ImageRef> {

    /**
     * 过期的聊天图的引用：消息早于 before 发出（或者消息已经没了），而且没有还没处理的举报
     */
    @Select("""
            SELECT r.id FROM image_ref r
            LEFT JOIN chat_message m ON m.id = r.refId
            WHERE r.refType = 'chat'
              AND (m.id IS NULL OR m.createTime < #{before})
              AND NOT EXISTS (SELECT 1 FROM chat_report p WHERE p.messageId = r.refId AND p.status = 0)
            ORDER BY r.id
            LIMIT #{limit}
            """)
    List<Long> selectExpiredChatRefIds(@Param("before") Date before, @Param("limit") int limit);
}
