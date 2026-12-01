package com.hjl.oj.judge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.judge.codesandbox.model.ExecuteCaseRequest;
import com.hjl.oj.model.dto.question.JudgeCase;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import com.hjl.oj.model.enums.JudgeValueTypeEnum;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 将结构化题目输入编码为程序的标准输入：一个参数一行，每个值写成 JSON（字符串带引号，数组、矩阵是 JSON 数组）。
 * 字符串里的空格、换行都在引号里转义，不会和行分隔混在一起；各语言的初始代码按行读、用 JSON 解析。
 */
@Component
public class JudgeInputEncoder {

    public List<ExecuteCaseRequest> encode(JudgeCaseConfig config) {
        List<JudgeParameterDefinition> definitions = config.getInputDefinitions();
        List<ExecuteCaseRequest> executeCases = new ArrayList<>(config.getCases().size());
        for (JudgeCase judgeCase : config.getCases()) {
            StringBuilder input = new StringBuilder();
            for (int i = 0; i < definitions.size(); i++) {
                input.append(encodeValue(definitions.get(i).getType(), judgeCase.getInputs().get(i))).append('\n');
            }
            executeCases.add(ExecuteCaseRequest.builder().input(input.toString()).build());
        }
        return executeCases;
    }

    private String encodeValue(String type, JsonNode value) {
        JudgeValueTypeEnum valueType = JudgeValueTypeEnum.getEnumByValue(type);
        if (valueType == null || value == null || value.isNull()) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "判题输入类型错误");
        }
        return switch (valueType) {
            case INTEGER, LONG, DOUBLE, BOOLEAN -> value.asText();
            case STRING -> TextNode.valueOf(value.asText()).toString();
            case INTEGER_ARRAY, INTEGER_MATRIX, STRING_ARRAY -> value.toString();
        };
    }
}
