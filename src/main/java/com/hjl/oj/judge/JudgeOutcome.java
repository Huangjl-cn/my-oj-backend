package com.hjl.oj.judge;

/**
 * 一次判题的结局，调度器据此决定要不要暂停派发
 */
public enum JudgeOutcome {

    /**
     * 判完了（结果已经写好），沙箱是好的
     */
    COMPLETED,

    /**
     * 沙箱这次没给出结果，提交已退回排队，过一会儿再判
     */
    REQUEUED,

    /**
     * 沙箱一直没给出结果，已经派了 judge.queue.max-attempts 次，提交判为系统错误
     */
    GAVE_UP,

    /**
     * 后端这边出错（题目没了、没有用例、程序异常），提交判为系统错误；和沙箱好坏无关
     */
    FAILED,

    /**
     * 提交已经被别的判题线程领走了，什么也没做
     */
    SKIPPED
}
