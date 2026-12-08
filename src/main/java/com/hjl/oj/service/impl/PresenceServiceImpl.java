package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hjl.oj.mapper.FriendshipMapper;
import com.hjl.oj.model.entity.Friendship;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.FriendPresenceVO;
import com.hjl.oj.realtime.ConnectionListener;
import com.hjl.oj.realtime.RealtimeEvents;
import com.hjl.oj.realtime.RealtimeHub;
import com.hjl.oj.realtime.RealtimeProperties;
import com.hjl.oj.service.PresenceService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * 在线状态。推送通道告诉我们一个人第一条连接连上、最后一条连接断了（{@link ConnectionListener}）：
 * <ul>
 *   <li>连上就算在线；断了先等 {@code realtime.offline-grace-seconds}（60 秒），还没连回来才算下线，
 *   刷新页面、30 分钟一次的到时重连不会让状态闪一下。</li>
 *   <li>上线、下线时写 {@code user.lastSeenTime}，并推 {@code presence} 给开着网站的好友。
 *   停机时把还在线的人一起写一次。</li>
 * </ul>
 * 在线的人记在内存里，和推送通道一样只适用于单实例。
 */
@Slf4j
@Service
public class PresenceServiceImpl implements PresenceService, ConnectionListener {

    /**
     * 超过这么多天没来就不显示了
     */
    static final int MAX_LAST_SEEN_DAYS = 30;

    private static final int BATCH = 500;

    @Resource
    private RealtimeHub realtimeHub;

    @Resource
    private RealtimeProperties realtimeProperties;

    @Resource
    private FriendshipMapper friendshipMapper;

    @Resource
    private UserService userService;

    /**
     * 在线的人（包括最后一条连接刚断、还在等它连回来的）；改它要锁 this，读不用
     */
    private final Set<Long> online = ConcurrentHashMap.newKeySet();

    /**
     * 最后一条连接断了、等着到时检查的人（锁 this）
     */
    private final Map<Long, Leaving> leaving = new HashMap<>();

    private long sequence;

    private ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("presence").factory());

    private final ExecutorService workerPool = Executors.newVirtualThreadPerTaskExecutor();

    /**
     * 写库和推送放在这里，不占连接的线程
     */
    private Executor worker = workerPool;

    private LongSupplier clock = System::currentTimeMillis;

    private ZoneId zone = ZoneId.systemDefault();

    private volatile boolean closing;

    private record Leaving(long token, ScheduledFuture<?> check) {
    }

    @PostConstruct
    void start() {
        realtimeHub.setConnectionListener(this);
    }

    @PreDestroy
    void stop() {
        closing = true;
        realtimeHub.setConnectionListener(null);
        scheduler.shutdownNow();
        workerPool.shutdown();
        List<Long> ids;
        synchronized (this) {
            ids = new ArrayList<>(online);
            online.clear();
            leaving.clear();
        }
        try {
            touch(ids);
        } catch (RuntimeException e) {
            log.warn("停机时记最近在线时间失败：{}", e.getMessage());
        }
    }

    // region 连接

    @Override
    public void firstConnected(long userId) {
        if (closing) {
            return;
        }
        boolean cameOnline;
        synchronized (this) {
            Leaving pending = leaving.remove(userId);
            if (pending != null) {
                pending.check().cancel(false);
            }
            cameOnline = online.add(userId);
        }
        if (cameOnline) {
            worker.execute(() -> changed(userId, true));
        }
    }

    @Override
    public void lastDisconnected(long userId) {
        if (closing) {
            return;
        }
        synchronized (this) {
            if (!online.contains(userId) || leaving.containsKey(userId)) {
                return;
            }
            long token = ++sequence;
            try {
                ScheduledFuture<?> check = scheduler.schedule(() -> leaveIfGone(userId, token),
                        Math.max(0, realtimeProperties.getOfflineGraceSeconds()), TimeUnit.SECONDS);
                leaving.put(userId, new Leaving(token, check));
            } catch (RejectedExecutionException e) {
                // 正在停机
            }
        }
    }

    /**
     * 等的时间到了：还是一条连接都没有才算下线
     */
    void leaveIfGone(long userId, long token) {
        boolean wentOffline;
        synchronized (this) {
            Leaving pending = leaving.get(userId);
            if (pending == null || pending.token() != token) {
                return;
            }
            leaving.remove(userId);
            if (realtimeHub.connectionCount(userId) > 0) {
                // 已经连回来了，连上的通知还没到
                return;
            }
            wentOffline = online.remove(userId);
        }
        if (wentOffline) {
            changed(userId, false);
        }
    }

    private void changed(long userId, boolean nowOnline) {
        try {
            touch(List.of(userId));
            User user = userService.getById(userId);
            if (user == null || !shows(user)) {
                return;
            }
            FriendPresenceVO presence = new FriendPresenceVO();
            presence.setUserId(userId);
            presence.setOnline(nowOnline);
            presence.setLastSeenDays(nowOnline ? null : 0);
            tellFriends(userId, presence);
        } catch (RuntimeException e) {
            log.warn("更新用户 {} 的在线状态失败：{}", userId, e.getMessage());
        }
    }

    // endregion

    @Override
    public List<FriendPresenceVO> listFriends(User loginUser) {
        List<FriendPresenceVO> result = new ArrayList<>();
        if (!shows(loginUser)) {
            return result;
        }
        List<Long> ids = friendIds(loginUser.getId());
        if (ids.isEmpty()) {
            return result;
        }
        for (User friend : userService.listByIds(ids)) {
            if (!shows(friend)) {
                continue;
            }
            FriendPresenceVO presence = presenceOf(friend);
            if (Boolean.TRUE.equals(presence.getOnline()) || presence.getLastSeenDays() != null) {
                result.add(presence);
            }
        }
        return result;
    }

    @Override
    public void settingChanged(long userId) {
        // 他自己的其他标签页：看得到的好友变了，重新拉
        FriendPresenceVO self = new FriendPresenceVO();
        self.setUserId(userId);
        realtimeHub.publish(List.of(userId), RealtimeEvents.PRESENCE, self);
        User user = userService.getById(userId);
        if (user == null) {
            return;
        }
        FriendPresenceVO presence;
        if (shows(user)) {
            presence = presenceOf(user);
        } else {
            presence = new FriendPresenceVO();
            presence.setUserId(userId);
        }
        tellFriends(userId, presence);
    }

    @Override
    public boolean isOnline(long userId) {
        return online.contains(userId);
    }

    FriendPresenceVO presenceOf(User user) {
        FriendPresenceVO presence = new FriendPresenceVO();
        presence.setUserId(user.getId());
        boolean isOnline = isOnline(user.getId());
        presence.setOnline(isOnline);
        presence.setLastSeenDays(isOnline ? null : daysSince(user.getLastSeenTime()));
        return presence;
    }

    /**
     * 按日历算隔了几天（今天 0、昨天 1）；太久或不知道为空
     */
    Integer daysSince(Date lastSeen) {
        if (lastSeen == null) {
            return null;
        }
        LocalDate day = lastSeen.toInstant().atZone(zone).toLocalDate();
        LocalDate today = Instant.ofEpochMilli(clock.getAsLong()).atZone(zone).toLocalDate();
        long days = Math.max(0, ChronoUnit.DAYS.between(day, today));
        return days > MAX_LAST_SEEN_DAYS ? null : (int) days;
    }

    /**
     * 推给开着网站、自己也显示在线状态的好友（关了的人看不到别人）
     */
    private void tellFriends(long userId, FriendPresenceVO presence) {
        List<Long> connected = friendIds(userId).stream()
                .filter(id -> realtimeHub.connectionCount(id) > 0)
                .toList();
        if (connected.isEmpty()) {
            return;
        }
        List<Long> targets = userService.listByIds(connected).stream()
                .filter(PresenceServiceImpl::shows)
                .map(User::getId)
                .toList();
        if (!targets.isEmpty()) {
            realtimeHub.publish(targets, RealtimeEvents.PRESENCE, presence);
        }
    }

    private List<Long> friendIds(long userId) {
        return friendshipMapper.selectList(new QueryWrapper<Friendship>().select("friendId").eq("userId", userId))
                .stream().map(Friendship::getFriendId).toList();
    }

    /**
     * 记下这些人最近在网站上的时间；不算改资料
     */
    private void touch(List<Long> ids) {
        if (ids.isEmpty()) {
            return;
        }
        Date now = new Date(clock.getAsLong());
        for (int from = 0; from < ids.size(); from += BATCH) {
            List<Long> batch = ids.subList(from, Math.min(ids.size(), from + BATCH));
            userService.update(new UpdateWrapper<User>()
                    .in("id", batch)
                    .set("lastSeenTime", now)
                    .setSql("updateTime = updateTime"));
        }
    }

    private static boolean shows(User user) {
        return user.getShowOnline() == null || user.getShowOnline() != 0;
    }

    void setScheduler(ScheduledExecutorService scheduler) {
        this.scheduler = scheduler;
    }

    void setWorker(Executor worker) {
        this.worker = worker;
    }

    void setClock(LongSupplier clock, ZoneId zone) {
        this.clock = clock;
        this.zone = zone;
    }
}
