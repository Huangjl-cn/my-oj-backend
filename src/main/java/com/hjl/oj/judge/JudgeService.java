package com.hjl.oj.judge;

/**
 * 判题服务
 */
public interface JudgeService {

    /**
     * 领取（WAITING → RUNNING）并判一个提交；已经被别的线程领走时返回 {@link JudgeOutcome#SKIPPED}
     *
     * @param questionSubmitId 题目提交 id
     */
    JudgeOutcome processSubmission(long questionSubmitId);

    /**
     * 判一个已经领取（RUNNING）的提交，结果写回提交表。不抛异常：任何出错都落成某种结局
     *
     * @param questionSubmitId 题目提交 id
     */
    JudgeOutcome judgeClaimed(long questionSubmitId);

    /**
     * 沙箱现在连不连得上（探活，不判题）。不抛异常，出错当作连不上
     */
    boolean sandboxAvailable();
}
