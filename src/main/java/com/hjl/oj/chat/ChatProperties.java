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

    /**
     * 每人每分钟最多回应几次（和消息分开计数）
     */
    private int reactionsPerMinute = 60;

    /**
     * 每人 24 小时内最多举报几次
     */
    private int reportsPerDay = 20;

    /**
     * 被几个不同的人举报（还没处理）后，暂停给陌生人发消息和加好友
     */
    private int reportPauseReporters = 3;

    /**
     * 管理员「禁止私信」禁几天
     */
    private int muteDays = 7;
    /**
     * 聊天里的图片发出后保留几天，过了就看不到、随后被清理（被举报还没处理的留到处理完）
     */
    private int imageRetentionDays = 30;
}
