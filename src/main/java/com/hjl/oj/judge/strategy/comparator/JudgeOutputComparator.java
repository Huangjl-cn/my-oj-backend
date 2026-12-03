package com.hjl.oj.judge.strategy.comparator;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.judge.strategy.model.JudgeContext;
import com.hjl.oj.judge.strategy.model.JudgeTestCase;
import com.hjl.oj.model.enums.JudgeInfoMessageEnum;
import com.hjl.oj.model.enums.JudgeValueTypeEnum;
import com.hjl.oj.service.JudgeCaseDataService;
import com.hjl.oj.service.QuestionJudgeCaseService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

/**
 * 按题目声明的输出类型比较结构化预期值和程序标准输出。
 */
@Component
public class JudgeOutputComparator {

    private static final String NO_OUTPUT = "<无输出>";

    private static final double DOUBLE_TOLERANCE = 1e-6;

    /**
     * 错误信息里每段内容（输入、预期输出、实际输出）最多显示这么多字符，大用例只给开头
     */
    private static final int MESSAGE_PART_CHARS = 1000;

    private final ObjectMapper objectMapper;

    private final JudgeCaseDataService judgeCaseDataService;

    public JudgeOutputComparator(ObjectMapper objectMapper, JudgeCaseDataService judgeCaseDataService) {
        this.objectMapper = objectMapper;
        this.judgeCaseDataService = judgeCaseDataService;
    }

    public JudgeInfo compare(JudgeContext judgeContext, JudgeInfo result) {
        List<JudgeTestCase> judgeCases = judgeContext.getJudgeCases();
        List<String> outputList = Optional.ofNullable(judgeContext.getOutputList()).orElse(List.of());
        int comparableSize = Math.min(judgeCases.size(), outputList.size());
        String outputType = judgeContext.getJudgeCaseConfig().getOutputDefinition().getType();

        for (int i = 0; i < comparableSize; i++) {
            JudgeTestCase judgeCase = judgeCases.get(i);
            String actualOutput = outputList.get(i);
            if (!matchesExpected(outputType, judgeCase.expectedOutput(), actualOutput)) {
                result.setMessage(wrongAnswerMessage(i, judgeCase, actualOutput));
                recordFailedCase(result, i, judgeCase);
                return result;
            }
        }

        if (outputList.size() < judgeCases.size()) {
            int failedIndex = outputList.size();
            result.setMessage(wrongAnswerMessage(failedIndex, judgeCases.get(failedIndex), NO_OUTPUT));
            recordFailedCase(result, failedIndex, judgeCases.get(failedIndex));
            return result;
        }
        if (outputList.size() > judgeCases.size()) {
            result.setMessage("Wrong Answer\n预期输出数量: " + judgeCases.size()
                    + "\n实际输出数量: " + outputList.size());
            return result;
        }

        result.setMessage(JudgeInfoMessageEnum.ACCEPTED.getValue());
        return result;
    }

    /**
     * 程序输出是不是一个合法的输出类型的值，并且和预期值相等
     */
    public boolean matchesExpected(String outputType, JsonNode expected, String actualOutput) {
        JsonNode actualValue = parseOutput(actualOutput);
        if (actualValue != null && actualValue.isNull() && isNodeType(outputType)) {
            // 自己写输出时，空链表、空树可能打印成 null，和 [] 一样
            actualValue = objectMapper.createArrayNode();
        }
        return judgeCaseDataService.matches(outputType, actualValue) && equalsValue(outputType, expected, actualValue);
    }

    private static boolean isNodeType(String type) {
        return JudgeValueTypeEnum.LINKED_LIST.getValue().equals(type)
                || JudgeValueTypeEnum.BINARY_TREE.getValue().equals(type);
    }

    /**
     * 把程序输出读成一个 JSON 值；空的、不是 JSON、后面还有别的内容都返回 null
     */
    public JsonNode parseOutput(String output) {
        if (StringUtils.isBlank(output)) {
            return null;
        }
        try (JsonParser parser = objectMapper.createParser(output)) {
            JsonNode value = objectMapper.readTree(parser);
            if (value == null || parser.nextToken() != null) {
                return null;
            }
            return value;
        } catch (IOException e) {
            return null;
        }
    }

    private boolean equalsValue(String type, JsonNode expected, JsonNode actual) {
        JudgeValueTypeEnum valueType = JudgeValueTypeEnum.getEnumByValue(type);
        if (valueType == null) {
            return false;
        }
        return switch (valueType) {
            case INTEGER -> expected.intValue() == actual.intValue();
            case LONG -> toBigInteger(expected).equals(toBigInteger(actual));
            case DOUBLE -> Math.abs(expected.doubleValue() - actual.doubleValue()) <= DOUBLE_TOLERANCE;
            case BOOLEAN -> expected.booleanValue() == actual.booleanValue();
            case STRING -> expected.textValue().equals(actual.textValue());
            case INTEGER_ARRAY -> equalsIntegerArray(expected, actual);
            case INTEGER_MATRIX -> equalsIntegerMatrix(expected, actual);
            case STRING_ARRAY -> equalsStringArray(expected, actual);
            case LINKED_LIST -> equalsIntegerArray(expected, actual);
            case BINARY_TREE -> equalsTree(expected, actual);
        };
    }

    /**
     * 两棵树的层序数组去掉末尾的 null 以后逐个相同。合法的层序数组去掉末尾的 null 就是唯一的写法，
     * 所以这就是比树的结构和值；出题人多写了末尾的 null 也不影响
     */
    private boolean equalsTree(JsonNode expected, JsonNode actual) {
        int size = trimmedSize(expected);
        if (size != trimmedSize(actual)) {
            return false;
        }
        for (int i = 0; i < size; i++) {
            JsonNode left = expected.get(i);
            JsonNode right = actual.get(i);
            if (left.isNull() != right.isNull() || !left.isNull() && left.intValue() != right.intValue()) {
                return false;
            }
        }
        return true;
    }

    private static int trimmedSize(JsonNode tree) {
        int size = tree.size();
        while (size > 0 && tree.get(size - 1).isNull()) {
            size--;
        }
        return size;
    }

    private BigInteger toBigInteger(JsonNode value) {
        return new BigInteger(value.asText());
    }

    private boolean equalsIntegerArray(JsonNode expected, JsonNode actual) {
        if (expected.size() != actual.size()) {
            return false;
        }
        for (int i = 0; i < expected.size(); i++) {
            if (expected.get(i).intValue() != actual.get(i).intValue()) {
                return false;
            }
        }
        return true;
    }

    private boolean equalsIntegerMatrix(JsonNode expected, JsonNode actual) {
        if (expected.size() != actual.size()) {
            return false;
        }
        for (int i = 0; i < expected.size(); i++) {
            if (!equalsIntegerArray(expected.get(i), actual.get(i))) {
                return false;
            }
        }
        return true;
    }

    private boolean equalsStringArray(JsonNode expected, JsonNode actual) {
        if (expected.size() != actual.size()) {
            return false;
        }
        for (int i = 0; i < expected.size(); i++) {
            if (!expected.get(i).textValue().equals(actual.get(i).textValue())) {
                return false;
            }
        }
        return true;
    }

    private String wrongAnswerMessage(int index, JudgeTestCase judgeCase, String actualOutput) {
        return "Wrong Answer\n用例: " + (index + 1)
                + "\n输入:\n" + clipForMessage(judgeCase.input())
                + "\n预期输出:\n" + clipForMessage(judgeCase.expectedOutput().toString())
                + "\n实际输出:\n" + clipForMessage(StringUtils.defaultIfBlank(actualOutput, NO_OUTPUT));
    }

    /**
     * 在判题信息里记下出错的用例：第几个、id、内容指纹，以及输入或预期输出有没有只显示开头
     */
    public static void recordFailedCase(JudgeInfo result, int index, JudgeTestCase judgeCase) {
        result.setCaseIndex(index + 1);
        result.setCaseId(judgeCase.id());
        result.setCaseHash(QuestionJudgeCaseService.fingerprint(judgeCase.input(), judgeCase.expectedText()));
        result.setCaseTruncated(judgeCase.input().length() > MESSAGE_PART_CHARS
                || judgeCase.expectedText().length() > MESSAGE_PART_CHARS);
    }

    /**
     * 判题信息里一段内容最多显示 1000 个字符，大用例只给开头和总长度
     */
    public static String clipForMessage(String text) {
        if (text.length() <= MESSAGE_PART_CHARS) {
            return text;
        }
        return text.substring(0, MESSAGE_PART_CHARS) + "…（共 " + text.length() + " 个字符）";
    }
}
