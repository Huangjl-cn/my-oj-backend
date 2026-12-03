package com.hjl.oj.judge.strategy.comparator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.judge.strategy.model.JudgeContext;
import com.hjl.oj.judge.strategy.model.JudgeTestCase;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeValueDefinition;
import com.hjl.oj.model.enums.JudgeInfoMessageEnum;
import com.hjl.oj.service.JudgeCaseDataService;
import com.hjl.oj.service.QuestionJudgeCaseService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JudgeOutputComparatorTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final JudgeOutputComparator comparator = new JudgeOutputComparator(
            objectMapper, new JudgeCaseDataService());

    @Test
    void arrayComparisonUsesJsonValuesInsteadOfRawFormatting() {
        JudgeContext context = context(
                "INTEGER_ARRAY",
                List.of(judgeCase("[1,2,3]", List.of(1, 2, 3))),
                List.of("[1, 2, 3]"));

        JudgeInfo result = comparator.compare(context, acceptedInfo());

        assertEquals(JudgeInfoMessageEnum.ACCEPTED.getValue(), result.getMessage());
    }

    @Test
    void treesCompareByStructureIgnoringTrailingNulls() throws Exception {
        assertTrue(comparator.matchesExpected("BINARY_TREE", objectMapper.readTree("[1,null,2,null,null]"),
                "[1,null,2]"));
        assertTrue(comparator.matchesExpected("BINARY_TREE", objectMapper.readTree("[1,null,2]"),
                "[1, null, 2, null]"));
        assertFalse(comparator.matchesExpected("BINARY_TREE", objectMapper.readTree("[1,null,2]"), "[1,2]"));
        assertFalse(comparator.matchesExpected("BINARY_TREE", objectMapper.readTree("[1,null,2]"), "[1,null,3]"));
        // 不是合法的层序数组：第 4 个节点没有父节点
        assertFalse(comparator.matchesExpected("BINARY_TREE", objectMapper.readTree("[1]"), "[1,null,null,2]"));
    }

    @Test
    void emptyListsAndTreesMayBePrintedAsNull() throws Exception {
        assertTrue(comparator.matchesExpected("BINARY_TREE", objectMapper.readTree("[]"), "null"));
        assertTrue(comparator.matchesExpected("LINKED_LIST", objectMapper.readTree("[]"), "null"));
        assertTrue(comparator.matchesExpected("LINKED_LIST", objectMapper.readTree("[3,2,1]"), "[3,2,1]"));
        assertFalse(comparator.matchesExpected("LINKED_LIST", objectMapper.readTree("[1]"), "null"));
        assertFalse(comparator.matchesExpected("INTEGER_ARRAY", objectMapper.readTree("[]"), "null"));
    }

    @Test
    void wrongAnswerContainsOnlyTheFirstFailedCase() {
        JudgeContext context = context(
                "INTEGER",
                List.of(judgeCase("1", 3), judgeCase("5", 11)),
                List.of("4", "12"));

        JudgeInfo result = comparator.compare(context, acceptedInfo());

        assertEquals("Wrong Answer\n用例: 1\n输入:\n1\n预期输出:\n3\n实际输出:\n4",
                result.getMessage());
        assertFalse(result.getMessage().contains("11"));
        assertFalse(result.getMessage().contains("12"));
    }

    @Test
    void extraDebugOutputIsWrongAnswer() {
        JudgeContext context = context(
                "INTEGER_ARRAY",
                List.of(judgeCase("[1]", List.of(1))),
                List.of("debug\n[1]"));

        JudgeInfo result = comparator.compare(context, acceptedInfo());

        assertEquals("Wrong Answer\n用例: 1\n输入:\n[1]\n预期输出:\n[1]\n实际输出:\ndebug\n[1]",
                result.getMessage());
    }

    @Test
    void wrongAnswerRecordsWhichCaseFailed() {
        JudgeContext context = context("INTEGER", List.of(judgeCase("1", 3), judgeCase("5", 11)), List.of("3", "12"));

        JudgeInfo result = comparator.compare(context, acceptedInfo());

        assertEquals(2, result.getCaseIndex());
        assertEquals(QuestionJudgeCaseService.fingerprint("5", "11"), result.getCaseHash());
        assertFalse(result.getCaseTruncated());
    }

    @Test
    void largeInputsAreClippedInTheMessage() {
        String bigInput = "[" + "1,".repeat(5000) + "1]";
        JudgeContext context = context("INTEGER", List.of(judgeCase(bigInput, 1)), List.of("2"));

        String message = comparator.compare(context, acceptedInfo()).getMessage();

        assertTrue(message.contains("…（共 " + bigInput.length() + " 个字符）"));
        assertTrue(message.length() < 1200);
        assertTrue(comparator.compare(context, acceptedInfo()).getCaseTruncated());
    }

    private JudgeContext context(String outputType, List<JudgeTestCase> cases, List<String> outputList) {
        JudgeValueDefinition outputDefinition = new JudgeValueDefinition();
        outputDefinition.setType(outputType);
        JudgeCaseConfig config = new JudgeCaseConfig();
        config.setOutputDefinition(outputDefinition);

        JudgeContext context = new JudgeContext();
        context.setJudgeCaseConfig(config);
        context.setJudgeCases(cases);
        context.setOutputList(outputList);
        return context;
    }

    private JudgeTestCase judgeCase(String input, Object expectedOutput) {
        return new JudgeTestCase(input, objectMapper.valueToTree(expectedOutput));
    }

    private JudgeInfo acceptedInfo() {
        JudgeInfo judgeInfo = new JudgeInfo();
        judgeInfo.setMessage(JudgeInfoMessageEnum.ACCEPTED.getValue());
        return judgeInfo;
    }
}
