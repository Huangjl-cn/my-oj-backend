package com.hjl.oj.judge.strategy.model;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 判题时的一个用例
 *
 * @param input          交给程序的标准输入（一行一个参数，不含最后的换行）
 * @param expectedOutput 预期输出
 */
public record JudgeTestCase(String input, JsonNode expectedOutput) {
}
