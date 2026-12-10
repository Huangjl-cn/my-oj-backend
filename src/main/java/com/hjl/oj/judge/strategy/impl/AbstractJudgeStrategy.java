package com.hjl.oj.judge.strategy.impl;

import cn.hutool.json.JSONUtil;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.judge.strategy.JudgeStrategy;
import com.hjl.oj.judge.strategy.comparator.JudgeOutputComparator;
import com.hjl.oj.judge.strategy.model.JudgeContext;
import com.hjl.oj.judge.strategy.model.JudgeTestCase;
import com.hjl.oj.model.dto.question.JudgeConfig;
import com.hjl.oj.model.enums.ExecuteStatusEnum;
import com.hjl.oj.model.enums.JudgeInfoMessageEnum;
import org.apache.commons.lang3.StringUtils;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 判题流程模板，语言策略只覆盖确有差异的规则。
 */
public abstract class AbstractJudgeStrategy implements JudgeStrategy {

    @Override
    public final JudgeInfo evaluate(JudgeContext judgeContext) {
        JudgeInfo executeInfo = judgeContext.getJudgeInfo();
        long memory = executeInfo == null ? 0L : Optional.ofNullable(executeInfo.getMemory()).orElse(0L);
        long time = executeInfo == null ? 0L : Optional.ofNullable(executeInfo.getTime()).orElse(0L);
        JudgeInfo result = new JudgeInfo();
        result.setMemory(memory);
        result.setTime(time);

        JudgeInfoMessageEnum executionFailure = getExecutionFailure(judgeContext.getExecuteStatus());
        if (executionFailure != null) {
            String sandboxMessage = executeInfo == null ? null : executeInfo.getMessage();
            String message = StringUtils.defaultIfBlank(sandboxMessage, executionFailure.getValue());
            if (executionFailure == JudgeInfoMessageEnum.RUNTIME_ERROR) {
                message = withFailedCase(message, judgeContext, result);
            }
            result.setMessage(message);
            return result;
        }

        JudgeConfig judgeConfig = JSONUtil.toBean(
                judgeContext.getQuestion().getJudgeConfig(), JudgeConfig.class);
        if (memory > memoryLimitWithAllowance(judgeConfig.getMemoryLimit())) {
            result.setMessage(JudgeInfoMessageEnum.MEMORY_LIMIT_EXCEEDED.getValue());
            return result;
        }
        if (time > timeLimitWithAllowance(judgeConfig.getTimeLimit())) {
            result.setMessage(JudgeInfoMessageEnum.TIME_LIMIT_EXCEEDED.getValue());
            return result;
        }

        result.setMessage(JudgeInfoMessageEnum.ACCEPTED.getValue());
        return result;
    }

    /**
     * 运行出错、超时、内存超限、输出超限：沙箱在第一个出错的用例停下，它的输出是 outputList 的最后一个，
     * 在结论和诊断之间写上是第几个用例和它的输入（大用例只给开头）
     */
    private static String withFailedCase(String message, JudgeContext judgeContext, JudgeInfo result) {
        List<JudgeTestCase> judgeCases = judgeContext.getJudgeCases();
        if (judgeCases == null || judgeCases.isEmpty()) {
            return message;
        }
        int outputs = judgeContext.getOutputList() == null ? 0 : judgeContext.getOutputList().size();
        int index = Math.max(0, Math.min(outputs, judgeCases.size()) - 1);
        JudgeOutputComparator.recordFailedCase(result, index, judgeCases.get(index));
        String verdict = StringUtils.substringBefore(message, "\n");
        String detail = StringUtils.substringAfter(message, "\n").strip();
        return verdict + "\n用例: " + (index + 1)
                + "\n输入:\n" + JudgeOutputComparator.clipForMessage(judgeCases.get(index).input())
                + (detail.isEmpty() ? "" : "\n详情:\n" + detail);
    }

    @Override
    public final long timeLimitWithAllowance(long timeLimit) {
        return timeLimit + additionalTimeLimit();
    }

    @Override
    public final long memoryLimitWithAllowance(long memoryLimit) {
        return memoryLimit + additionalMemoryLimit();
    }

    /**
     * 子类仅在语言确实需要额外时间补偿时覆盖。
     */
    protected long additionalTimeLimit() {
        return 0L;
    }

    /**
     * 子类仅在语言运行时确实需要额外内存补偿时覆盖，单位为 KB。
     */
    protected long additionalMemoryLimit() {
        return 0L;
    }

    private JudgeInfoMessageEnum getExecutionFailure(Integer executeStatus) {
        if (Objects.equals(executeStatus, ExecuteStatusEnum.COMPILE_ERROR.getValue())) {
            return JudgeInfoMessageEnum.COMPILE_ERROR;
        }
        if (Objects.equals(executeStatus, ExecuteStatusEnum.RUNTIME_ERROR.getValue())) {
            return JudgeInfoMessageEnum.RUNTIME_ERROR;
        }
        if (Objects.equals(executeStatus, ExecuteStatusEnum.SYSTEM_ERROR.getValue())) {
            return JudgeInfoMessageEnum.SYSTEM_ERROR;
        }
        return null;
    }

}
