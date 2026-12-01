package com.hjl.oj.judge.strategy.impl;

import cn.hutool.json.JSONUtil;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.judge.strategy.JudgeStrategy;
import com.hjl.oj.judge.strategy.model.JudgeContext;
import com.hjl.oj.model.dto.question.JudgeConfig;
import com.hjl.oj.model.enums.ExecuteStatusEnum;
import com.hjl.oj.model.enums.JudgeInfoMessageEnum;
import org.apache.commons.lang3.StringUtils;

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
            result.setMessage(StringUtils.defaultIfBlank(sandboxMessage, executionFailure.getValue()));
            return result;
        }

        JudgeConfig judgeConfig = JSONUtil.toBean(
                judgeContext.getQuestion().getJudgeConfig(), JudgeConfig.class);
        if (memory > judgeConfig.getMemoryLimit() + additionalMemoryLimit()) {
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

    @Override
    public final long timeLimitWithAllowance(long timeLimit) {
        return timeLimit + additionalTimeLimit();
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
