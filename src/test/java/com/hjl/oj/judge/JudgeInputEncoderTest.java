package com.hjl.oj.judge;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.judge.codesandbox.model.ExecuteCaseRequest;
import com.hjl.oj.model.dto.question.JudgeCase;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JudgeInputEncoderTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void writesOneJsonValuePerLine() {
        JudgeCaseConfig config = new JudgeCaseConfig();
        config.setInputDefinitions(List.of(
                definition("label", "STRING"),
                definition("nums", "INTEGER_ARRAY"),
                definition("matrix", "INTEGER_MATRIX")));
        JudgeCase judgeCase = new JudgeCase();
        judgeCase.setInputs(List.of(
                objectMapper.valueToTree("hello world"),
                objectMapper.valueToTree(List.of(1, 2, 3)),
                objectMapper.valueToTree(List.of(List.of(1, 2), List.of(3, 4)))));
        config.setCases(List.of(judgeCase));

        List<ExecuteCaseRequest> result = new JudgeInputEncoder().encode(config);

        assertEquals("\"hello world\"\n[1,2,3]\n[[1,2],[3,4]]\n", result.getFirst().getInput());
    }

    @Test
    void scalarsAreWrittenAsJsonAndStringsStayOnOneLine() {
        JudgeCaseConfig config = new JudgeCaseConfig();
        config.setInputDefinitions(List.of(
                definition("n", "INTEGER"),
                definition("big", "LONG"),
                definition("rate", "DOUBLE"),
                definition("flag", "BOOLEAN"),
                definition("text", "STRING")));
        JudgeCase judgeCase = new JudgeCase();
        judgeCase.setInputs(List.of(
                objectMapper.valueToTree(-3),
                objectMapper.valueToTree(9007199254740993L),
                objectMapper.valueToTree(1.5),
                objectMapper.valueToTree(true),
                objectMapper.valueToTree("a \"quoted\"\nline")));
        config.setCases(List.of(judgeCase));

        String input = new JudgeInputEncoder().encode(config).getFirst().getInput();

        assertEquals("-3\n9007199254740993\n1.5\ntrue\n\"a \\\"quoted\\\"\\nline\"\n", input);
        assertEquals(5, input.split("\n").length);
    }

    private JudgeParameterDefinition definition(String name, String type) {
        JudgeParameterDefinition definition = new JudgeParameterDefinition();
        definition.setName(name);
        definition.setType(type);
        return definition;
    }
}
