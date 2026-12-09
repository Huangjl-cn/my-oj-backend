package com.hjl.oj.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 会话里每个人自己的状态
 */
@TableName(value = "chat_member")
@Data
public class ChatMember implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long conversationId;

    private Long userId;

    /**
     * 对方
     */
    private Long peerId;

    /**
     * 读到哪条消息
     */
    private Long lastReadId;

    /**
     * 删除会话时的最后一条消息，之前的不再显示
     */
    private Long clearedId;

    /**
     * 1 = 不在会话列表里（删除了，或者对方打开了会话还没发消息）；来新消息时重新出现
     */
    private Integer hidden;

    private Integer pinned;

    private Integer muted;

    /**
     * 标为完成时的最后一条消息；有更新的消息就回到列表
     */
    private Long doneId;

    /**
     * 我在这个会话里发过消息：不是好友时用来判断能不能接着发
     */
    private Integer hasSent;

    /**
     * 不是好友时，我先打招呼的时间（每天打招呼的人数有上限）
     */
    private Date greetTime;

    private Date createTime;
}
