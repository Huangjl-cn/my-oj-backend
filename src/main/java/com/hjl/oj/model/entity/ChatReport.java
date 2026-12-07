package com.hjl.oj.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 举报：一条消息，或者一个人的资料
 */
@TableName(value = "chat_report")
@Data
public class ChatReport implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long reporterId;

    /**
     * message 消息 / user 资料（ChatReportTargetEnum）
     */
    private String targetType;

    /**
     * 被举报的人
     */
    private Long targetUserId;

    /**
     * 被举报的消息（举报资料时为空）
     */
    private Long messageId;

    private Long conversationId;

    /**
     * ChatReportReasonEnum
     */
    private String reason;

    @ToString.Exclude
    private String detail;

    /**
     * 举报时的内容（JSON）：消息是 ChatReportSnapshot 的消息部分，资料是昵称、头像、简介
     */
    @ToString.Exclude
    private String snapshot;

    /**
     * 0 待处理 / 1 已处理 / 2 驳回（ChatReportStatusEnum）
     */
    private Integer status;

    /**
     * 怎么处理的：delete、clear、mute、ban 逗号分隔；驳回是 reject
     */
    private String result;

    private Long handlerId;

    private Date handleTime;

    private Date createTime;
}
