package com.hjl.oj.service;

import com.hjl.oj.model.entity.Notification;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.NotificationListVO;

import java.util.List;

/**
 * 通知：举报、题目反馈、题目审核的结果发给当事人。规则见 AGENTS.md「通知」。
 * 只依赖自己的表和 RealtimeHub：举报、反馈、题目、聊天都可以用它，它不能反过来依赖它们
 */
public interface NotificationService {

    /**
     * 发通知：在调用方的事务里写，提交后推 notification 给收的人
     */
    void send(List<Notification> notifications);

    /**
     * 我的通知，新的在前；beforeId 往前翻
     */
    NotificationListVO list(Long beforeId, Integer limit, User loginUser);

    /**
     * 没读的条数
     */
    int countUnread(long userId);

    /**
     * 全部标为已读
     */
    boolean markRead(User loginUser);

    /**
     * 「通知」标为完成（同时全部已读），或者移回消息列表；来了新通知自动回到列表
     */
    boolean setDone(boolean done, User loginUser);

    /**
     * 删用户：他的通知一起删掉
     */
    void removeUser(long userId);
}
