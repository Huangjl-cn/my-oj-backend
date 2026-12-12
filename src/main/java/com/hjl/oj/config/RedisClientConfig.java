package com.hjl.oj.config;

import io.lettuce.core.ClientOptions;
import org.springframework.boot.autoconfigure.data.redis.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 连 Redis 的客户端（Lettuce）的设置。开发、测试默认不连 Redis，这里的 bean 没人用，也不影响
 */
@Configuration
public class RedisClientConfig {

    /**
     * 连接断开时命令直接失败，不排队等重连。默认会排着等到超时（spring.data.redis.timeout，0.5 秒），
     * 一个登录用户的请求要读好几次会话，Redis 挂掉的那几秒里，每个请求都要卡一两秒、占着一个线程。
     * 断开期间照样在后台自动重连，连上以后马上恢复。
     */
    @Bean
    LettuceClientOptionsBuilderCustomizer rejectCommandsWhileDisconnected() {
        return builder -> builder.disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
    }
}
