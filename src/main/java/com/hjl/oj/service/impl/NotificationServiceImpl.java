package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hjl.oj.mapper.NotificationMapper;
import com.hjl.oj.mapper.NotificationStateMapper;
import com.hjl.oj.model.entity.Notification;
import com.hjl.oj.model.entity.NotificationState;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.NotificationListVO;
import com.hjl.oj.model.vo.NotificationVO;
import com.hjl.oj.realtime.RealtimeEvents;
import com.hjl.oj.realtime.RealtimeHub;
import com.hjl.oj.service.NotificationService;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

@Service
public class NotificationServiceImpl implements NotificationService {

    static final int DEFAULT_PAGE_SIZE = 20;

    static final int MAX_PAGE_SIZE = 50;

    /**
     * 和表里的列一样长
     */
    static final int MAX_TITLE_LENGTH = 512;

    static final int MAX_CONTENT_LENGTH = 256;

    @Resource
    private NotificationMapper notificationMapper;

    @Resource
    private NotificationStateMapper stateMapper;

    @Resource
    private RealtimeHub realtimeHub;

    @Override
    public void send(List<Notification> notifications) {
        for (Notification notification : notifications) {
            notification.setId(null);
            notification.setTitle(StringUtils.abbreviate(notification.getTitle(), MAX_TITLE_LENGTH));
            notification.setContent(StringUtils.abbreviate(notification.getContent(), MAX_CONTENT_LENGTH));
            if (notification.getCreateTime() == null) {
                notification.setCreateTime(new Date());
            }
            notificationMapper.insert(notification);
            realtimeHub.publish(List.of(notification.getUserId()), RealtimeEvents.NOTIFICATION,
                    toVO(notification, false));
        }
    }

    @Override
    public NotificationListVO list(Long beforeId, Integer limit, User loginUser) {
        long me = loginUser.getId();
        int size = limit == null || limit <= 0 ? DEFAULT_PAGE_SIZE : Math.min(limit, MAX_PAGE_SIZE);
        List<Notification> rows = notificationMapper.selectList(new QueryWrapper<Notification>()
                .eq("userId", me)
                .lt(beforeId != null, "id", beforeId)
                .orderByDesc("id")
                .last("limit " + (size + 1)));
        boolean hasMore = rows.size() > size;
        if (hasMore) {
            rows = new ArrayList<>(rows.subList(0, size));
        }
        NotificationState state = stateOf(me);
        long readId = nz(state == null ? null : state.getReadId());
        NotificationListVO vo = new NotificationListVO();
        vo.setRecords(rows.stream().map(row -> toVO(row, row.getId() <= readId)).toList());
        vo.setHasMore(hasMore);
        vo.setUnread(countAfter(me, readId));
        vo.setDone(isDone(state, latestId(me)));
        return vo;
    }

    @Override
    public int countUnread(long userId) {
        NotificationState state = stateOf(userId);
        return countAfter(userId, nz(state == null ? null : state.getReadId()));
    }

    @Override
    public boolean markRead(User loginUser) {
        long me = loginUser.getId();
        long latest = latestId(me);
        if (latest == 0) {
            return true;
        }
        NotificationState state = ensureState(me);
        if (nz(state.getReadId()) >= latest) {
            return true;
        }
        stateMapper.update(null, new UpdateWrapper<NotificationState>()
                .eq("userId", me).lt("readId", latest)
                .set("readId", latest));
        publishState(me, 0, isDone(state, latest));
        return true;
    }

    @Override
    public boolean setDone(boolean done, User loginUser) {
        long me = loginUser.getId();
        long latest = latestId(me);
        if (done && latest == 0) {
            return true;
        }
        NotificationState state = ensureState(me);
        UpdateWrapper<NotificationState> update = new UpdateWrapper<NotificationState>().eq("userId", me);
        if (done) {
            update.set("doneId", latest).set("readId", Math.max(nz(state.getReadId()), latest));
        } else {
            update.set("doneId", 0);
        }
        stateMapper.update(null, update);
        int unread = done ? 0 : countAfter(me, nz(state.getReadId()));
        publishState(me, unread, done);
        return true;
    }

    @Override
    public void removeUser(long userId) {
        notificationMapper.delete(new QueryWrapper<Notification>().eq("userId", userId));
        stateMapper.deleteById(userId);
    }

    /**
     * 标为完成以后没有新通知
     */
    private static boolean isDone(NotificationState state, long latest) {
        long doneId = nz(state == null ? null : state.getDoneId());
        return doneId > 0 && latest <= doneId;
    }

    private int countAfter(long userId, long readId) {
        return Math.toIntExact(notificationMapper.selectCount(new QueryWrapper<Notification>()
                .eq("userId", userId).gt("id", readId)));
    }

    /**
     * 最新一条通知的 id，没有是 0
     */
    private long latestId(long userId) {
        List<Notification> rows = notificationMapper.selectList(new QueryWrapper<Notification>()
                .select("id").eq("userId", userId).orderByDesc("id").last("limit 1"));
        return rows.isEmpty() ? 0 : nz(rows.get(0).getId());
    }

    private NotificationState stateOf(long userId) {
        return stateMapper.selectById(userId);
    }

    private NotificationState ensureState(long userId) {
        NotificationState state = stateOf(userId);
        if (state != null) {
            return state;
        }
        NotificationState created = new NotificationState();
        created.setUserId(userId);
        created.setReadId(0L);
        created.setDoneId(0L);
        try {
            stateMapper.insert(created);
            return created;
        } catch (DuplicateKeyException e) {
            // 别的标签页同时建好了
            return stateOf(userId);
        }
    }

    /**
     * 我开着的其他标签页跟着改未读和「完成」
     */
    private void publishState(long userId, int unread, boolean done) {
        realtimeHub.publish(List.of(userId), RealtimeEvents.NOTIFICATION_STATE,
                Map.of("unread", unread, "done", done));
    }

    static NotificationVO toVO(Notification notification, boolean read) {
        NotificationVO vo = new NotificationVO();
        vo.setId(notification.getId());
        vo.setType(notification.getType());
        vo.setResult(notification.getResult());
        vo.setRefId(notification.getRefId());
        vo.setQuestionId(notification.getQuestionId());
        vo.setSubType(notification.getSubType());
        vo.setTitle(notification.getTitle());
        vo.setContent(notification.getContent());
        vo.setRead(read);
        vo.setCreateTime(notification.getCreateTime());
        return vo;
    }

    private static long nz(Long value) {
        return value == null ? 0 : value;
    }
}
