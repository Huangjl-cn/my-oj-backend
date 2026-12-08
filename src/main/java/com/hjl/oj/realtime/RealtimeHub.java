package com.hjl.oj.realtime;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 实时推送：每个登录用户的每个标签页一条 SSE 连接（GET /realtime/stream），连接记在内存里。
 * <p>只适用于单实例部署：多实例时别的实例上的连接收不到，要改成经 Redis 发布订阅转发。
 * <p>推送只是「提醒」，数据先写库：推丢了也不丢数据，页面重连（ready 事件）后自己补拉。
 * 有事务时等提交后再推，免得页面收到提醒去拉的时候还读不到。
 * <p>发送放在虚拟线程上，一个网络慢的连接不会拖住发消息的请求和别人的推送。
 */
@Slf4j
@Component
public class RealtimeHub {

    private final RealtimeProperties properties;

    private final Map<Long, CopyOnWriteArrayList<SseEmitter>> connections = new ConcurrentHashMap<>();

    private final ScheduledExecutorService heartbeat =
            Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("realtime-heartbeat").factory());

    private final ExecutorService senderPool = Executors.newVirtualThreadPerTaskExecutor();

    private Executor sender = senderPool;

    private Supplier<SseEmitter> emitterFactory;

    private volatile ConnectionListener listener;

    public RealtimeHub(RealtimeProperties properties) {
        this.properties = properties;
        long timeout = Duration.ofMinutes(properties.getConnectionTimeoutMinutes()).toMillis();
        this.emitterFactory = () -> new SseEmitter(timeout);
    }

    @PostConstruct
    void start() {
        long seconds = Math.max(5, properties.getHeartbeatSeconds());
        heartbeat.scheduleWithFixedDelay(this::beat, seconds, seconds, TimeUnit.SECONDS);
    }

    @PreDestroy
    void stop() {
        // 停机时关掉连接不算有人下线（在线状态自己在停机时记下最近在线时间）
        listener = null;
        heartbeat.shutdownNow();
        connections.values().forEach(list -> list.forEach(SseEmitter::complete));
        connections.clear();
        senderPool.shutdown();
    }

    /**
     * 登记一条连接，先发一个 ready
     */
    public SseEmitter connect(long userId) {
        SseEmitter emitter = emitterFactory.get();
        emitter.onCompletion(() -> remove(userId, emitter));
        emitter.onTimeout(() -> remove(userId, emitter));
        emitter.onError(error -> remove(userId, emitter));
        List<SseEmitter> overflow = new ArrayList<>();
        boolean[] first = {false};
        connections.compute(userId, (id, list) -> {
            first[0] = list == null;
            CopyOnWriteArrayList<SseEmitter> emitters = list == null ? new CopyOnWriteArrayList<>() : list;
            emitters.add(emitter);
            while (emitters.size() > Math.max(1, properties.getMaxConnectionsPerUser())) {
                overflow.add(emitters.remove(0));
            }
            return emitters;
        });
        overflow.forEach(SseEmitter::complete);
        ConnectionListener current = listener;
        if (first[0] && current != null) {
            current.firstConnected(userId);
        }
        send(userId, emitter, SseEmitter.event().name(RealtimeEvents.READY).reconnectTime(3000).data("ok"));
        return emitter;
    }

    /**
     * 没登录：发一个 denied 就结束，页面收到后不再重连
     */
    public SseEmitter denied(int code) {
        SseEmitter emitter = new SseEmitter(1000L);
        try {
            emitter.send(SseEmitter.event().name(RealtimeEvents.DENIED).data(String.valueOf(code)));
        } catch (IOException e) {
            log.debug("发 denied 失败", e);
        }
        emitter.complete();
        return emitter;
    }

    /**
     * 推给这些人的所有连接；在事务里调用时等提交以后再推
     */
    public void publish(Collection<Long> userIds, String event, Object data) {
        List<Long> targets = new ArrayList<>(new LinkedHashSet<>(userIds));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatch(targets, event, data);
                }
            });
        } else {
            dispatch(targets, event, data);
        }
    }

    /**
     * 关掉这个人的所有连接（改了密码、重置了密码时）：页面会自己重连，会话已失效的连不上
     */
    public void disconnect(long userId) {
        List<SseEmitter> list = connections.remove(userId);
        if (list != null) {
            list.forEach(SseEmitter::complete);
            notifyLast(userId);
        }
    }

    public int connectionCount(long userId) {
        List<SseEmitter> list = connections.get(userId);
        return list == null ? 0 : list.size();
    }

    /**
     * 在线状态登记自己（只有一个）
     */
    public void setConnectionListener(ConnectionListener listener) {
        this.listener = listener;
    }

    void setEmitterFactory(Supplier<SseEmitter> emitterFactory) {
        this.emitterFactory = emitterFactory;
    }

    void setSender(Executor sender) {
        this.sender = sender;
    }

    void beat() {
        connections.forEach((userId, list) -> list.forEach(emitter ->
                sender.execute(() -> send(userId, emitter, SseEmitter.event().comment("hb")))));
    }

    private void dispatch(List<Long> userIds, String event, Object data) {
        for (Long userId : userIds) {
            List<SseEmitter> list = connections.get(userId);
            if (list == null) {
                continue;
            }
            for (SseEmitter emitter : list) {
                // 构造器只能用一次（build 时会往里追加），每条连接各建一个
                sender.execute(() -> send(userId, emitter,
                        SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON)));
            }
        }
    }

    private void send(long userId, SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException e) {
            // 浏览器已经断开：去掉这条连接（Spring 会自己结束它）
            log.debug("推送失败，去掉用户 {} 的一条连接：{}", userId, e.getMessage());
            remove(userId, emitter);
        }
    }

    private void remove(long userId, SseEmitter emitter) {
        boolean[] last = {false};
        connections.computeIfPresent(userId, (id, list) -> {
            if (!list.remove(emitter)) {
                return list;
            }
            last[0] = list.isEmpty();
            return last[0] ? null : list;
        });
        if (last[0]) {
            notifyLast(userId);
        }
    }

    private void notifyLast(long userId) {
        ConnectionListener current = listener;
        if (current != null) {
            current.lastDisconnected(userId);
        }
    }
}
