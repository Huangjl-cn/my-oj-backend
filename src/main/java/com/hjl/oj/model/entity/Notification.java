package com.hjl.oj.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.hjl.oj.model.enums.NotificationResultEnum;
import com.hjl.oj.model.enums.NotificationTypeEnum;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 通知：举报、题目反馈、题目审核的结果。存发通知时的快照，文字由页面拼
 */
@TableName(value = "notification")
@Data
public class Notification implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    /**
     * 雪花 id，按 id 排就是时间顺序
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 发给谁
     */
    private Long userId;

    /**
     * NotificationTypeEnum
     */
    private String type;

    /**
     * NotificationResultEnum
     */
    private String result;

    /**
     * 反馈、举报、题目的 id
     */
    private Long refId;

    /**
     * 点开去哪道题（反馈、审核）
     */
    private Long questionId;

    /**
     * 反馈的类型；举报的是 message 还是 user
     */
    private String subType;

    /**
     * 发通知时的题目名、被举报人的名字
     */
    private String title;

    /**
     * 管理员的回复、没通过的理由
     */
    private String content;

    private Date createTime;

    public static Notification of(long userId, NotificationTypeEnum type, NotificationResultEnum result,
                                  long refId) {
        Notification notification = new Notification();
        notification.setUserId(userId);
        notification.setType(type.getValue());
        notification.setResult(result.getValue());
        notification.setRefId(refId);
        return notification;
    }
}
