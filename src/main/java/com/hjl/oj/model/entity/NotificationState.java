package com.hjl.oj.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 每人一行：通知读到哪条、标为完成时最新的是哪条
 */
@TableName(value = "notification_state")
@Data
public class NotificationState implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.INPUT)
    private Long userId;

    /**
     * 读到哪条通知
     */
    private Long readId;

    /**
     * 标为完成时最新的一条；有比它新的通知就回到消息列表
     */
    private Long doneId;
}
