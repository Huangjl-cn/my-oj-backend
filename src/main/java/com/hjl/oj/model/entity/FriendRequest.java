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
 * 好友申请（status 见 FriendRequestStatusEnum）
 */
@TableName(value = "friend_request")
@Data
public class FriendRequest implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long fromUserId;

    private Long toUserId;

    private Integer status;

    /**
     * 待处理时为 fromUserId:toUserId，处理后清空：同一对人同时只有一条待处理的申请
     */
    private String pendingKey;

    private Date createTime;

    private Date handleTime;
}
