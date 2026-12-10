package com.hjl.oj.judge.queue;

/**
 * 判一个提交时沙箱没给出结果（判题线程在把提交退回排队之前发出）。调度器收到后马上暂停派发：
 * 要是等判题线程返回以后再暂停，中间别的判题刚好判完、空出名额，调度器会立刻又领走这个刚退回的提交，
 * 白白用掉它一次派发机会
 */
public record SandboxFailedEvent(long questionSubmitId) {
}
