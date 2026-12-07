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
 * 一对一会话：一对人只有一个（userLow < userHigh）
 */
@TableName(value = "chat_conversation")
@Data
public class ChatConversation implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long userLow;

    private Long userHigh;

    private Long lastMessageId;

    private Date lastMessageTime;

    private Date createTime;
}
