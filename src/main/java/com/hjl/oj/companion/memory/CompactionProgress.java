package com.hjl.oj.companion.memory;

/**
 * 压缩上下文的进度：较早的对话按段交给模型整理（见 {@link MemoryCompactor}），开始时和每整理完一段报一次。
 * 流式接口把它推给页面（「整理之前的对话 2/5」），连接上一直有数据，nginx 不会因为太久没数据断开
 */
@FunctionalInterface
public interface CompactionProgress {

    CompactionProgress NONE = (done, total) -> {
    };

    /**
     * @param done  整理完了几段（开始时是 0）
     * @param total 一共几段
     */
    void update(int done, int total);
}
