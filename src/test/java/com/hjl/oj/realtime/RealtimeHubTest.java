package com.hjl.oj.realtime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RealtimeHubTest {

    private RealtimeHub hub;

    private final List<TestEmitter> created = new ArrayList<>();

    @BeforeEach
    void setUp() {
        RealtimeProperties properties = new RealtimeProperties();
        properties.setMaxConnectionsPerUser(2);
        hub = new RealtimeHub(properties);
        hub.setSender(Runnable::run);
        hub.setEmitterFactory(() -> {
            TestEmitter emitter = new TestEmitter();
            created.add(emitter);
            return emitter;
        });
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void aNewConnectionGetsReady() {
        hub.connect(1);
        assertEquals(1, hub.connectionCount(1));
        assertTrue(created.get(0).text().contains("event:ready"));
    }

    @Test
    void tooManyTabsCloseTheOldest() {
        hub.connect(1);
        hub.connect(1);
        hub.connect(1);
        assertEquals(2, hub.connectionCount(1));
        assertTrue(created.get(0).completed);
        assertFalse(created.get(2).completed);
    }

    @Test
    void publishReachesEveryTabOfTheTargetsOnly() {
        hub.connect(1);
        hub.connect(1);
        hub.connect(2);
        hub.publish(List.of(1L), RealtimeEvents.MESSAGE, Map.of("id", 5));
        assertTrue(created.get(0).text().contains("event:message"));
        assertTrue(created.get(1).text().contains("event:message"));
        assertFalse(created.get(2).text().contains("event:message"));
    }

    @Test
    void aBrokenConnectionIsDropped() {
        hub.connect(1);
        created.get(0).broken = true;
        hub.publish(List.of(1L), RealtimeEvents.MESSAGE, Map.of());
        assertEquals(0, hub.connectionCount(1));
    }

    @Test
    void finishedConnectionsAreForgotten() {
        hub.connect(1);
        created.get(0).complete();
        assertEquals(0, hub.connectionCount(1));
        hub.connect(1);
        created.get(1).timeout();
        assertEquals(0, hub.connectionCount(1));
    }

    @Test
    void insideATransactionItWaitsForTheCommit() {
        hub.connect(1);
        TransactionSynchronizationManager.initSynchronization();
        hub.publish(List.of(1L), RealtimeEvents.READ, Map.of());
        assertFalse(created.get(0).text().contains("event:read\n"));
        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.afterCommit();
        }
        assertTrue(created.get(0).text().contains("event:read\n"));
    }

    @Test
    void heartbeatsGoToEveryConnection() {
        hub.connect(1);
        hub.connect(2);
        hub.beat();
        assertTrue(created.get(0).text().contains(":hb"));
        assertTrue(created.get(1).text().contains(":hb"));
    }

    // region 在线状态的通知

    @Test
    void theListenerHearsTheFirstAndLastConnectionOnly() {
        List<String> heard = listen();
        hub.connect(1);
        hub.connect(1);
        assertEquals(List.of("on 1"), heard);

        created.get(0).complete();
        assertEquals(List.of("on 1"), heard);
        created.get(1).timeout();
        assertEquals(List.of("on 1", "off 1"), heard);
    }

    @Test
    void closingTheOldestTabForANewOneIsNotLeaving() {
        List<String> heard = listen();
        hub.connect(1);
        hub.connect(1);
        hub.connect(1);
        assertEquals(List.of("on 1"), heard);
    }

    @Test
    void aBrokenLastConnectionCountsAsLeaving() {
        List<String> heard = listen();
        hub.connect(1);
        created.get(0).broken = true;
        hub.publish(List.of(1L), RealtimeEvents.MESSAGE, Map.of());
        assertEquals(List.of("on 1", "off 1"), heard);
    }

    @Test
    void disconnectingSomeoneIsLeavingOnce() {
        List<String> heard = listen();
        hub.connect(1);
        hub.connect(1);
        hub.disconnect(1);
        assertEquals(List.of("on 1", "off 1"), heard);
    }

    @Test
    void shuttingDownIsNotLeaving() {
        List<String> heard = listen();
        hub.connect(1);
        hub.stop();
        assertEquals(List.of("on 1"), heard);
    }

    private List<String> listen() {
        List<String> heard = new ArrayList<>();
        hub.setConnectionListener(new ConnectionListener() {
            @Override
            public void firstConnected(long userId) {
                heard.add("on " + userId);
            }

            @Override
            public void lastDisconnected(long userId) {
                heard.add("off " + userId);
            }
        });
        return heard;
    }

    // endregion

    /**
     * 记下发了什么；可以模拟浏览器断开（send 抛 IOException）和结束、超时
     */
    static class TestEmitter extends SseEmitter {

        private final StringBuilder sent = new StringBuilder();

        private final List<Runnable> onDone = new ArrayList<>();

        private Runnable onTimeoutCallback = () -> {
        };

        boolean broken;

        boolean completed;

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            if (broken) {
                throw new IOException("closed");
            }
            builder.build().forEach(part -> sent.append(part.getData()));
        }

        @Override
        public synchronized void onCompletion(Runnable callback) {
            onDone.add(callback);
        }

        @Override
        public synchronized void onTimeout(Runnable callback) {
            onTimeoutCallback = callback;
        }

        @Override
        public synchronized void onError(Consumer<Throwable> callback) {
        }

        @Override
        public synchronized void complete() {
            completed = true;
            onDone.forEach(Runnable::run);
        }

        void timeout() {
            onTimeoutCallback.run();
        }

        String text() {
            return sent.toString();
        }
    }
}
