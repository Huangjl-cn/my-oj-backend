package com.hjl.oj.realtime;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 实时推送通道（realtime.*）
 */
@Data
@ConfigurationProperties(prefix = "realtime")
public class RealtimeProperties {

    /**
     * 每隔几秒发一次心跳（SSE 注释行），防止 nginx 和浏览器把空闲连接断掉；要比 nginx 的读超时短得多
     */
    private int heartbeatSeconds = 25;

    /**
     * 一条连接最长保持多少分钟，到时后端结束它，浏览器自己重连
     */
    private int connectionTimeoutMinutes = 30;

    /**
     * 每人最多同时几条连接（每个标签页一条），多出来的关掉最早的
     */
    private int maxConnectionsPerUser = 5;

    /**
     * 最后一条连接断了多少秒还没连回来才算下线：刷新页面、到时重连都会先断一下，免得状态来回闪
     */
    private int offlineGraceSeconds = 60;
}
