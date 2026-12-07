package com.hjl.oj.chat;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 好友和聊天的上限（chat.*）。规则见 AGENTS.md「好友和聊天」
 */
@Data
@ConfigurationProperties(prefix = "chat")
public class ChatProperties {

    /**
     * 一条消息最多多少个字符
     */
    private int maxMessageLength = 2000;

    /**
     * 每人每分钟最多发几条消息（单实例内存里计数）
     */
    private int messagesPerMinute = 30;

    /**
     * 不是好友时，每人每天最多给几个人先打招呼
     */
    private int greetingsPerDay = 20;

    /**
     * 每人每天最多发几次好友申请
     */
    private int friendRequestsPerDay = 20;

    /**
     * 好友申请几天没处理就过期
     */
    private int requestExpireDays = 7;

    /**
     * 申请被忽略后，几天内不能再向同一个人申请
     */
    private int requestCooldownDays = 3;

    /**
     * 发出后多少秒内可以撤回
     */
    private int recallSeconds = 120;

    /**
     * 会话列表最多返回几个（按最后一条消息的时间）
     */
    private int maxConversations = 200;

    /**
     * 备注最多几个字
     */
    private int remarkMaxLength = 20;
}
