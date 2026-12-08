package com.hjl.oj.realtime;

/**
 * 一个人的推送连接从无到有、从有到无时通知（在线状态用）。
 * <p>在连接的线程或推送失败的线程上直接调用，实现里不要做慢事，也不要抛异常。
 */
public interface ConnectionListener {

    /**
     * 这个人原来一条连接都没有，现在连上了一条
     */
    void firstConnected(long userId);

    /**
     * 这个人最后一条连接断了（刷新页面、到时重连也会先断一下）
     */
    void lastDisconnected(long userId);
}
