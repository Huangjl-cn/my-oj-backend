package com.hjl.oj.judge.queue;

/**
 * 有新提交进了队列（提交的事务提交以后由调度器收到，立刻派发，不等下一轮轮询）
 */
public record SubmissionQueuedEvent(long questionSubmitId) {
}
