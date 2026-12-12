package com.hjl.oj.config;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.resource.Delay;
import org.springframework.boot.autoconfigure.data.redis.ClientResourcesBuilderCustomizer;
import org.springframework.boot.autoconfigure.data.redis.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * 连 Redis 的客户端（Lettuce）的设置。开发、测试默认不连 Redis，这里的 bean 没人用，也不影响
 */
@Configuration
public class RedisClientConfig {

    /**
     * 断开以后重连的间隔最长多久
     */
    static final Duration MAX_RECONNECT_DELAY = Duration.ofSeconds(2);

    /**
     * 连接断开时命令直接失败，不排队等重连。默认会排着等到超时（spring.data.redis.timeout，0.5 秒），
     * 一个登录用户的请求要读好几次会话，Redis 挂掉的那几秒里，每个请求都要卡一两秒、占着一个线程。
     * 断开期间照样在后台自动重连，连上以后马上恢复。
     */
    @Bean
    LettuceClientOptionsBuilderCustomizer rejectCommandsWhileDisconnected() {
        return builder -> builder.disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
    }

    /**
     * 重连的间隔最长 2 秒。Lettuce 默认从 1 毫秒起每次翻倍、最长 30 秒：Redis 停得越久，回来时离下一次重连越远，
     * 最多还要再等 30 秒才能登录（健康检查每次新开连接，早就是 UP 了）。改成最长 2 秒，Redis 回来 2 秒内就能用；
     * 断开期间多试几次连接不费什么，Lettuce 自己限了日志（5 秒内只记一次）
     */
    @Bean
    ClientResourcesBuilderCustomizer reconnectWithinTwoSeconds() {
        return builder -> builder.reconnectDelay(
                Delay.exponential(Duration.ZERO, MAX_RECONNECT_DELAY, 2, TimeUnit.MILLISECONDS));
    }
}
