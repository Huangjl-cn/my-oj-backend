package com.hjl.oj.cleanup;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 定期删掉只增不删的表里的旧数据（data-cleanup.*）：鸭鸭的轨迹、通知、处理过的好友申请。
 * 提交、聊天消息、和鸭鸭的对话是业务数据，不删
 */
@Data
@ConfigurationProperties(prefix = "data-cleanup")
public class DataCleanupProperties {

    /**
     * 关掉就不定时清理
     */
    private boolean enabled = true;

    /**
     * 只数会删多少条、记日志，不真删。第一次上线先这样看一眼数字，再改成 false
     */
    private boolean dryRun = true;

    /**
     * 每天 4:45（4:30 是图片清理）
     */
    private String cron = "0 45 4 * * *";

    /**
     * 鸭鸭的轨迹（每一轮和每一步）留几天
     */
    private int traceDays = 90;

    /**
     * 通知留几天
     */
    private int notificationDays = 180;

    /**
     * 处理过（通过、忽略、过期）的好友申请留几天；一直没人处理的按申请时间算
     */
    private int friendRequestDays = 90;

    /**
     * 每批删几条（按 id），批和批之间停一下，不长时间占着表
     */
    private int batchSize = 500;

    private long pauseMillis = 100;

    /**
     * 每张表一次最多删几条，没删完的第二天接着删（第一次上线时积了很多也不会一口气删完）
     */
    private int maxRowsPerRun = 20000;
}
