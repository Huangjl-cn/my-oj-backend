package com.hjl.oj.judge.strategy.model;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 判题时的一个用例
 *
 * @param id             用例表里的 id（测试里可以为 null）
 * @param input          交给程序的标准输入（一行一个参数，不含最后的换行）
 * @param expectedText   预期输出原文（算内容指纹用）
 * @param expectedOutput 预期输出
 */
public record JudgeTestCase(Long id, String input, String expectedText, JsonNode expectedOutput) {

    public JudgeTestCase(String input, JsonNode expectedOutput) {
        this(null, input, expectedOutput.toString(), expectedOutput);
    }
}
