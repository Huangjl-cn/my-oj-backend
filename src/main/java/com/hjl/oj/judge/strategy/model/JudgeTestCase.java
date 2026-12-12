package com.hjl.oj.judge.strategy.model;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.function.Supplier;

/**
 * 判题时的一个用例
 *
 * <p>预期输出在比较这个用例时才解析（{@link #expectedOutput()}），不留着：一道题最多 200 个用例、
 * 每个预期输出最多 1MB，一开始就全部解析成 JSON 树要占几百 MB，而大多数提交在前几个用例就停了。
 *
 * <p>输入也是用到时才取（{@link #input()}，取过一次就记住）：判题请求只带输入的指纹，沙箱缓存着输入；
 * 只有沙箱没缓存、或者要在结果里给出错用例的输入时才从库里读（一个输入最多 8MB）。
 *
 * @param id           用例表里的 id（测试里可以为 null）
 * @param inputSource  交给程序的标准输入（一行一个参数，不含最后的换行）
 * @param stdinHash    标准输入（input 加末尾换行）的 SHA-256，用例表的生成列；没有时为 null（判题请求带上输入原文）
 * @param expectedText 预期输出原文（算内容指纹用）
 * @param expected     解析预期输出，每次调用解析一次
 */
public record JudgeTestCase(Long id, Supplier<String> inputSource, String stdinHash, String expectedText,
                            Supplier<JsonNode> expected) {

    public JudgeTestCase {
        inputSource = remembered(inputSource);
    }

    public JudgeTestCase(Long id, String input, String expectedText, Supplier<JsonNode> expected) {
        this(id, () -> input, null, expectedText, expected);
    }

    public JudgeTestCase(String input, JsonNode expectedOutput) {
        this(null, input, expectedOutput.toString(), () -> expectedOutput);
    }

    /**
     * 交给程序的标准输入（不含最后的换行），第一次用到时取
     */
    public String input() {
        return inputSource.get();
    }

    /**
     * 预期输出（现解析）
     */
    public JsonNode expectedOutput() {
        return expected.get();
    }

    private static Supplier<String> remembered(Supplier<String> source) {
        return new Supplier<>() {
            private volatile String value;

            @Override
            public String get() {
                String current = value;
                if (current == null) {
                    current = source.get();
                    value = current;
                }
                return current;
            }
        };
    }
}
