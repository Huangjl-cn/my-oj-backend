package com.hjl.oj.config;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.resource.ClientResources;
import io.lettuce.core.resource.Delay;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class RedisClientConfigTest {

    private final RedisClientConfig config = new RedisClientConfig();

    @Test
    void rejectsCommandsWhileDisconnected() {
        ClientOptions.Builder builder = ClientOptions.builder();

        config.rejectCommandsWhileDisconnected().customize(builder);

        assertThat(builder.build().getDisconnectedBehavior())
                .isEqualTo(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
    }

    @Test
    void reconnectsAtLeastEveryTwoSecondsHoweverLongRedisWasDown() {
        ClientResources.Builder builder = mock(ClientResources.Builder.class);
        ArgumentCaptor<Delay> delay = ArgumentCaptor.forClass(Delay.class);

        config.reconnectWithinTwoSeconds().customize(builder);

        verify(builder).reconnectDelay(delay.capture());
        // 开头几次很快（1、2、4 毫秒…），之后不超过 2 秒；默认的会涨到 30 秒
        assertThat(delay.getValue().createDelay(1)).isEqualTo(Duration.ofMillis(1));
        assertThat(delay.getValue().createDelay(5)).isEqualTo(Duration.ofMillis(16));
        for (long attempt = 1; attempt <= 1_000; attempt++) {
            assertThat(delay.getValue().createDelay(attempt)).isLessThanOrEqualTo(Duration.ofSeconds(2));
        }
        assertThat(delay.getValue().createDelay(20)).isEqualTo(Duration.ofSeconds(2));
        assertThat(Delay.exponential().createDelay(20)).isEqualTo(Duration.ofSeconds(30));
    }
}
