package com.hjl.oj.judge.strategy;

import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.judge.strategy.model.JudgeContext;

/**
 * 判题策略
 */
public interface JudgeStrategy {

    /**
     * 根据沙箱结果和题目限制评估判题结果
     *
     * @param judgeContext 上下文
     * @return 判题信息
     */
    JudgeInfo evaluate(JudgeContext judgeContext);

    /**
     * 题目时间限制加上这门语言的补偿（毫秒）：交给沙箱当 CPU 时间上限，判超时也按它
     */
    long timeLimitWithAllowance(long timeLimit);

    /**
     * 题目内存限制加上这门语言的补偿（KB）：判内存超限按它
     */
    long memoryLimitWithAllowance(long memoryLimit);
}
