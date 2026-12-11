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
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * 实时推送：每个登录用户的每个标签页一条 SSE 连接（GET /realtime/stream），连接记在内存里。
 * <p>只适用于单实例部署：多实例时别的实例上的连接收不到，要改成经 Redis 发布订阅转发。
 * <p>推送只是「提醒」，数据先写库：推丢了也不丢数据，页面重连（ready 事件）后自己补拉。
 * 有事务时等提交后再推，免得页面收到提醒去拉的时候还读不到。
 * <p>发送放在虚拟线程上，一个网络慢的连接不会拖住发消息的请求和别人的推送；同一条连接上的事件按顺序一个个发。
 * <p>每个事件带 id「启动标识-序号」（序号每人一个，从这次启动算起）。浏览器断线重连时把收到的最后一个 id 带回来
 * （浏览器自己重连时是 Last-Event-ID 头，页面新建连接时是 lastEventId 参数）：启动标识没变、序号也对得上，
 * 就是一个事件都没漏，ready 里说 resumed，页面不用重新拉数据。
 * <p>每条连接的时长在 connectionTimeoutMinutes 上下随机浮动、ready 里让浏览器隔 2～5 秒的随机时间再重连，
 * 免得同一时间连上的页面到时一起断、一起重连。
 */
@Slf4j
@Component
public class RealtimeHub {

    private final RealtimeProperties properties;

    private final Map<Long, CopyOnWriteArrayList<Connection>> connections = new ConcurrentHashMap<>();

    /**
     * 每人推到第几个事件了；推事件和登记连接都在这个对象上同步，保证每条连接收到的序号是连着的
     */
    private final Map<Long, Sequence> sequences = new ConcurrentHashMap<>();

    /**
     * 这次启动的标识：重启后序号从头算，旧页面带回来的 id 对不上，就知道可能漏了
     */
    private final String bootId = Long.toString(System.currentTimeMillis(), 36)
            + Integer.toString(ThreadLocalRandom.current().nextInt(36 * 36 * 36), 36);

    private final ScheduledExecutorService heartbeat =
            Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("realtime-heartbeat").factory());

    private final ExecutorService senderPool = Executors.newVirtualThreadPerTaskExecutor();

    private Executor sender = senderPool;

    private Supplier<SseEmitter> emitterFactory;

    private volatile ConnectionListener listener;

    public RealtimeHub(RealtimeProperties properties) {
        this.properties = properties;
        this.emitterFactory = () -> new SseEmitter(connectionTimeoutMillis());
    }

    /**
     * 这条连接保持多久：connectionTimeoutMinutes 上下浮动 connectionTimeoutJitterMinutes
     */
    long connectionTimeoutMillis() {
        long base = Duration.ofMinutes(properties.getConnectionTimeoutMinutes()).toMillis();
        long jitter = Duration.ofMinutes(Math.max(0, properties.getConnectionTimeoutJitterMinutes())).toMillis();
        long timeout = base - jitter + ThreadLocalRandom.current().nextLong(2 * jitter + 1);
        return Math.max(Duration.ofMinutes(1).toMillis(), timeout);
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
        connections.values().forEach(list -> list.forEach(connection -> connection.emitter.complete()));
        connections.clear();
        senderPool.shutdown();
    }

    public SseEmitter connect(long userId) {
        return connect(userId, null);
    }

    /**
     * 登记一条连接，先发一个 ready：data 是 {"resumed": true/false}，true 表示上一条连接之后的事件一个都没漏
     *
     * @param lastEventId 浏览器收到的最后一个事件的 id（没有就是第一次连）
     */
    public SseEmitter connect(long userId, String lastEventId) {
        SseEmitter emitter = emitterFactory.get();
        Connection connection = new Connection(userId, emitter);
        emitter.onCompletion(() -> remove(userId, connection));
        emitter.onTimeout(() -> remove(userId, connection));
        emitter.onError(error -> remove(userId, connection));
        List<Connection> overflow = new ArrayList<>();
        boolean[] first = {false};
        Sequence sequence = sequenceOf(userId);
        synchronized (sequence) {
            connections.compute(userId, (id, list) -> {
                first[0] = list == null;
                CopyOnWriteArrayList<Connection> current = list == null ? new CopyOnWriteArrayList<>() : list;
                current.add(connection);
                while (current.size() > Math.max(1, properties.getMaxConnectionsPerUser())) {
                    overflow.add(current.remove(0));
                }
                return current;
            });
            long seq = sequence.value;
            boolean resumed = (bootId + "-" + seq).equals(lastEventId);
            connection.enqueue(SseEmitter.event()
                    .id(bootId + "-" + seq)
                    .name(RealtimeEvents.READY)
                    .reconnectTime(ThreadLocalRandom.current().nextLong(2000, 5001))
                    .data(Map.of("resumed", resumed), MediaType.APPLICATION_JSON));
        }
        overflow.forEach(old -> old.emitter.complete());
        ConnectionListener current = listener;
        if (first[0] && current != null) {
            current.firstConnected(userId);
        }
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
        List<Connection> list = connections.remove(userId);
        if (list != null) {
            list.forEach(connection -> connection.emitter.complete());
            notifyLast(userId);
        }
    }

    public int connectionCount(long userId) {
        List<Connection> list = connections.get(userId);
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

    String bootId() {
        return bootId;
    }

    void beat() {
        connections.values().forEach(list -> list.forEach(connection ->
                connection.enqueue(SseEmitter.event().comment("hb"))));
    }

    private Sequence sequenceOf(long userId) {
        return sequences.computeIfAbsent(userId, id -> new Sequence());
    }

    private void dispatch(List<Long> userIds, String event, Object data) {
        for (Long userId : userIds) {
            // 没有连接也记一个序号：之后连上的页面带着旧 id 来，就知道中间漏了
            Sequence sequence = sequenceOf(userId);
            synchronized (sequence) {
                long seq = ++sequence.value;
                List<Connection> list = connections.get(userId);
                if (list == null) {
                    continue;
                }
                for (Connection connection : list) {
                    // 构造器只能用一次（build 时会往里追加），每条连接各建一个
                    connection.enqueue(SseEmitter.event().id(bootId + "-" + seq).name(event)
                            .data(data, MediaType.APPLICATION_JSON));
                }
            }
        }
    }

    private boolean send(long userId, Connection connection, SseEmitter.SseEventBuilder event) {
        try {
            connection.emitter.send(event);
            return true;
        } catch (IOException | IllegalStateException e) {
            // 浏览器已经断开：去掉这条连接（Spring 会自己结束它）
            log.debug("推送失败，去掉用户 {} 的一条连接：{}", userId, e.getMessage());
            remove(userId, connection);
            return false;
        }
    }

    private void remove(long userId, Connection connection) {
        connection.closed = true;
        boolean[] last = {false};
        connections.computeIfPresent(userId, (id, list) -> {
            if (!list.remove(connection)) {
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

    private static final class Sequence {

        private long value;
    }

    /**
     * 一条连接：要发的事件排队，一次只有一个线程在发，保证顺序（浏览器带回来的最后一个 id 之前的都收到了）
     */
    private final class Connection {

        private final long userId;

        private final SseEmitter emitter;

        private final Queue<SseEmitter.SseEventBuilder> queue = new ConcurrentLinkedQueue<>();

        private final AtomicBoolean sending = new AtomicBoolean();

        private volatile boolean closed;

        private Connection(long userId, SseEmitter emitter) {
            this.userId = userId;
            this.emitter = emitter;
        }

        private void enqueue(SseEmitter.SseEventBuilder event) {
            if (closed) {
                return;
            }
            queue.add(event);
            schedule();
        }

        private void schedule() {
            if (sending.compareAndSet(false, true)) {
                sender.execute(this::drain);
            }
        }

        private void drain() {
            try {
                SseEmitter.SseEventBuilder event;
                while ((event = queue.poll()) != null) {
                    if (closed || !send(userId, this, event)) {
                        queue.clear();
                        return;
                    }
                }
            } finally {
                sending.set(false);
            }
            if (!queue.isEmpty()) {
                schedule();
            }
        }
    }
}
