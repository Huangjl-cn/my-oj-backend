package com.hjl.oj.judge.strategy.model;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.function.Supplier;

/**
 * 判题时的一个用例
 *
 * <p>预期输出在比较这个用例时才解析（{@link #expectedOutput()}），不留着：一道题最多 200 个用例、
 * 每个预期输出最多 1MB，一开始就全部解析成 JSON 树要占几百 MB，而大多数提交在前几个用例就停了。
 *
 * @param id           用例表里的 id（测试里可以为 null）
 * @param input        交给程序的标准输入（一行一个参数，不含最后的换行）
 * @param expectedText 预期输出原文（算内容指纹用）
 * @param expected     解析预期输出，每次调用解析一次
 */
public record JudgeTestCase(Long id, String input, String expectedText, Supplier<JsonNode> expected) {

    public JudgeTestCase(String input, JsonNode expectedOutput) {
        this(null, input, expectedOutput.toString(), () -> expectedOutput);
    }

    /**
     * 预期输出（现解析）
     */
    public JsonNode expectedOutput() {
        return expected.get();
    }
}
