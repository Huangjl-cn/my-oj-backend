package com.hjl.oj.judge.strategy.impl;

import cn.hutool.json.JSONUtil;
import com.fasterxml.jackson.databind.node.IntNode;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.judge.strategy.model.JudgeContext;
import com.hjl.oj.judge.strategy.model.JudgeTestCase;
import com.hjl.oj.model.dto.question.JudgeConfig;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.enums.ExecuteStatusEnum;
import com.hjl.oj.model.enums.JudgeInfoMessageEnum;
import com.hjl.oj.service.QuestionJudgeCaseService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JudgeStrategyTest {

    @ParameterizedTest
    @ValueSource(ints = {2, 3})
    void executionFailureKeepsSandboxDiagnostic(int executeStatus) {
        JudgeContext context = buildContext(
                executeStatus,
                "sandbox stack trace",
                0L,
                0L,
                1024L,
                1000L);

        JudgeInfo result = new DefaultJudgeStrategy().evaluate(context);

        assertEquals("sandbox stack trace", result.getMessage());
    }

    @Test
    void runtimeFailuresNameTheCaseTheSandboxStoppedAt() {
        JudgeContext context = buildContext(3, "Time Limit Exceeded\nCPU time exceeded 3000 ms", 0L, 3000L,
                1024L, 1000L);
        context.setJudgeCases(List.of(
                new JudgeTestCase("[2,7]\n9", IntNode.valueOf(0)),
                new JudgeTestCase("[1,2]\n3", IntNode.valueOf(0)),
                new JudgeTestCase("[5]\n5", IntNode.valueOf(0))));
        // 第 1 个用例的输出加上出错的第 2 个用例的输出
        context.setOutputList(List.of("[0,1]", ""));

        JudgeInfo timeout = new DefaultJudgeStrategy().evaluate(context);
        assertEquals("Time Limit Exceeded\n用例: 2\n输入:\n[1,2]\n3\n详情:\nCPU time exceeded 3000 ms",
                timeout.getMessage());
        assertEquals(2, timeout.getCaseIndex());
        assertEquals(QuestionJudgeCaseService.fingerprint("[1,2]\n3", "0"), timeout.getCaseHash());

        context.getJudgeInfo().setMessage("Runtime Error");
        context.setOutputList(List.of());
        assertEquals("Runtime Error\n用例: 1\n输入:\n[2,7]\n9",
                new DefaultJudgeStrategy().evaluate(context).getMessage());
    }

    @Test
    void compileErrorsDoNotNameACase() {
        JudgeContext context = buildContext(2, "Compile Error\nMain.java:1: error", 0L, 0L, 1024L, 1000L);
        context.setJudgeCases(List.of(new JudgeTestCase("1", IntNode.valueOf(1))));
        context.setOutputList(List.of());

        assertEquals("Compile Error\nMain.java:1: error", new DefaultJudgeStrategy().evaluate(context).getMessage());
    }

    @Test
    void javaStrategyKeepsItsAdditionalTimeAllowance() {
        JudgeContext context = buildContext(
                ExecuteStatusEnum.ACCEPTED.getValue(),
                null,
                128L,
                2500L,
                1024L,
                1000L);

        JudgeInfo defaultResult = new DefaultJudgeStrategy().evaluate(context);
        JudgeInfo javaResult = new JavaLanguageJudgeStrategy().evaluate(context);

        assertEquals(JudgeInfoMessageEnum.TIME_LIMIT_EXCEEDED.getValue(), defaultResult.getMessage());
        assertEquals(JudgeInfoMessageEnum.ACCEPTED.getValue(), javaResult.getMessage());
    }

    @Test
    void languageStrategiesApplyTheirMemoryAllowance() {
        JudgeContext context = buildContext(
                ExecuteStatusEnum.ACCEPTED.getValue(),
                null,
                30 * 1024L,
                20L,
                16 * 1024L,
                1000L);

        assertEquals(JudgeInfoMessageEnum.MEMORY_LIMIT_EXCEEDED.getValue(),
                new CPlusPlusLanguageJudgeStrategy().evaluate(context).getMessage());
        assertEquals(JudgeInfoMessageEnum.ACCEPTED.getValue(),
                new GoLanguageJudgeStrategy().evaluate(context).getMessage());
        assertEquals(JudgeInfoMessageEnum.ACCEPTED.getValue(),
                new JavaLanguageJudgeStrategy().evaluate(context).getMessage());
        assertEquals(JudgeInfoMessageEnum.ACCEPTED.getValue(),
                new PythonLanguageJudgeStrategy().evaluate(context).getMessage());
        assertEquals(JudgeInfoMessageEnum.ACCEPTED.getValue(),
                new JavaScriptLanguageJudgeStrategy().evaluate(context).getMessage());
    }

    @Test
    void javaScriptGetsRoomForItsLargerRuntime() {
        // Node 空程序就要 50MB 左右，补偿 64MB；Python 只补 32MB
        JudgeContext context = buildContext(
                ExecuteStatusEnum.ACCEPTED.getValue(),
                null,
                60 * 1024L,
                20L,
                16 * 1024L,
                1000L);

        assertEquals(JudgeInfoMessageEnum.ACCEPTED.getValue(),
                new JavaScriptLanguageJudgeStrategy().evaluate(context).getMessage());
        assertEquals(JudgeInfoMessageEnum.MEMORY_LIMIT_EXCEEDED.getValue(),
                new PythonLanguageJudgeStrategy().evaluate(context).getMessage());
    }

    @Test
    void interpretedLanguagesApplyTheirTimeAllowance() {
        JudgeContext context = buildContext(
                ExecuteStatusEnum.ACCEPTED.getValue(),
                null,
                128L,
                1800L,
                1024L,
                1000L);

        assertEquals(JudgeInfoMessageEnum.TIME_LIMIT_EXCEEDED.getValue(),
                new CPlusPlusLanguageJudgeStrategy().evaluate(context).getMessage());
        assertEquals(JudgeInfoMessageEnum.TIME_LIMIT_EXCEEDED.getValue(),
                new GoLanguageJudgeStrategy().evaluate(context).getMessage());
        assertEquals(JudgeInfoMessageEnum.ACCEPTED.getValue(),
                new JavaLanguageJudgeStrategy().evaluate(context).getMessage());
        assertEquals(JudgeInfoMessageEnum.ACCEPTED.getValue(),
                new PythonLanguageJudgeStrategy().evaluate(context).getMessage());
        assertEquals(JudgeInfoMessageEnum.ACCEPTED.getValue(),
                new JavaScriptLanguageJudgeStrategy().evaluate(context).getMessage());
    }

    private JudgeContext buildContext(int executeStatus,
                                      String sandboxMessage,
                                      long memory,
                                      long time,
                                      long memoryLimit,
                                      long timeLimit) {
        JudgeInfo executeInfo = new JudgeInfo();
        executeInfo.setMessage(sandboxMessage);
        executeInfo.setMemory(memory);
        executeInfo.setTime(time);

        JudgeConfig judgeConfig = new JudgeConfig();
        judgeConfig.setMemoryLimit(memoryLimit);
        judgeConfig.setTimeLimit(timeLimit);
        Question question = new Question();
        question.setJudgeConfig(JSONUtil.toJsonStr(judgeConfig));

        JudgeContext context = new JudgeContext();
        context.setExecuteStatus(executeStatus);
        context.setJudgeInfo(executeInfo);
        context.setQuestion(question);
        return context;
    }
}
