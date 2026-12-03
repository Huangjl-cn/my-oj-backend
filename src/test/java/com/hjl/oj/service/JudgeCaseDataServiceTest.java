package com.hjl.oj.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import com.hjl.oj.model.dto.question.JudgeValueDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JudgeCaseDataServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final JudgeCaseDataService service = new JudgeCaseDataService();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "objectMapper", objectMapper);
    }

    @Test
    void definitionsRoundTripThroughJson() {
        JudgeCaseConfig config = config(List.of(definition("nums", "INTEGER_ARRAY"), definition("target", "INTEGER")),
                "INTEGER_ARRAY");

        JudgeCaseConfig restored = service.deserialize(service.validateAndSerialize(config));

        assertEquals(config, restored);
    }

    @Test
    void duplicateParameterNamesAreRejected() {
        JudgeCaseConfig config = config(List.of(definition("a", "INTEGER"), definition("a", "INTEGER")), "INTEGER");

        BusinessException exception = assertThrows(BusinessException.class, () -> service.validate(config));

        assertEquals("输入参数名称不能重复", exception.getMessage());
    }

    @Test
    void inputNeedsOneLinePerParameterOfTheRightType() {
        List<JudgeParameterDefinition> definitions = List.of(definition("nums", "INTEGER_ARRAY"),
                definition("target", "INTEGER"));

        assertNull(service.checkInputText(definitions, "[2,7,11,15]\n9"));
        assertEquals("输入有 1 行，应为 2 行（一行一个参数）", service.checkInputText(definitions, "[2,7,11,15]"));
        assertEquals("nums 第 3 个元素不是整数", service.checkInputText(definitions, "[1,2,3.5]\n9"));
        assertEquals("target 不是整数", service.checkInputText(definitions, "[1]\n\"9\""));
        assertNull(service.checkInputText(List.of(), ""));
    }

    @Test
    void valuesAreCheckedByType() {
        assertNull(service.checkValueText("INTEGER", " -7 "));
        assertEquals("超出 int 范围", service.checkValueText("INTEGER", "3000000000"));
        assertNull(service.checkValueText("LONG", "3000000000"));
        assertNull(service.checkValueText("LONG", "\"3000000000\""));
        assertNull(service.checkValueText("DOUBLE", "3"));
        assertEquals("不是 true 或 false", service.checkValueText("BOOLEAN", "1"));
        assertEquals("不是字符串（要带双引号）", service.checkValueText("STRING", "1"));
        assertNull(service.checkValueText("STRING_ARRAY", "[\"a\",\"b c\"]"));
        assertNull(service.checkValueText("INTEGER_MATRIX", "[[1,2],[3,4]]"));
        assertNull(service.checkValueText("INTEGER_MATRIX", "[]"));
        assertEquals("第 2 行长度和第 1 行不一样", service.checkValueText("INTEGER_MATRIX", "[[1,2],[3]]"));
        assertEquals("第 1 行第 2 个元素不是整数", service.checkValueText("INTEGER_MATRIX", "[[1,\"x\"]]"));
        assertEquals("要写成数组", service.checkValueText("INTEGER_ARRAY", "1"));
        assertEquals("后面多了内容", service.checkValueText("INTEGER", "1 2"));
        assertEquals("是空的", service.checkValueText("INTEGER", "  "));
        assertTrue(service.checkValueText("INTEGER_ARRAY", "[1,,2]").startsWith("不是合法的 JSON（第 1 行第 "));
        assertTrue(service.checkValueText("INTEGER_ARRAY", "[1,2").startsWith("不是合法的 JSON"));
    }

    @Test
    void listsAndTreesAreWrittenAsArrays() {
        assertNull(service.checkValueText("LINKED_LIST", "[1,2,3]"));
        assertNull(service.checkValueText("LINKED_LIST", "[]"));
        assertEquals("第 2 个元素不是整数", service.checkValueText("LINKED_LIST", "[1,null]"));

        assertNull(service.checkValueText("BINARY_TREE", "[1,null,2,3]"));
        assertNull(service.checkValueText("BINARY_TREE", "[]"));
        // 末尾多写的 null 不算错
        assertNull(service.checkValueText("BINARY_TREE", "[1,null,2,null,null,null,null]"));
        assertNull(service.checkValueText("BINARY_TREE", "[1,2,3,4,null,null,5,null,null,null,6]"));
        assertEquals("根节点不能是 null（空树写 []）", service.checkValueText("BINARY_TREE", "[null]"));
        assertEquals("第 4 个元素没有父节点（前面的空位都用完了）",
                service.checkValueText("BINARY_TREE", "[1,null,null,2]"));
        assertEquals("第 2 个元素不是整数", service.checkValueText("BINARY_TREE", "[1,\"x\"]"));
        assertEquals("要写成数组，例如 [1,null,2,3]", service.checkValueText("BINARY_TREE", "1"));
    }

    @Test
    void programOutputsForListsAndTreesMustBeValid() throws Exception {
        assertTrue(service.matches("LINKED_LIST", objectMapper.readTree("[1,2]")));
        assertTrue(service.matches("BINARY_TREE", objectMapper.readTree("[1,null,2]")));
        assertTrue(service.matches("BINARY_TREE", objectMapper.readTree("[]")));
        assertFalse(service.matches("BINARY_TREE", objectMapper.readTree("[null]")));
        assertFalse(service.matches("BINARY_TREE", objectMapper.readTree("[1,null,null,2]")));
        assertFalse(service.matches("BINARY_TREE", objectMapper.readTree("[1,1.5]")));
        assertFalse(service.matches("LINKED_LIST", objectMapper.readTree("[1,null]")));
    }

    @Test
    void bigArraysAreCheckedWithoutTrouble() {
        StringBuilder array = new StringBuilder("[");
        for (int i = 0; i < 1_000_000; i++) {
            array.append(i).append(',');
        }
        array.append("1]");

        assertNull(service.checkValueText("INTEGER_ARRAY", array.toString()));
    }

    @Test
    void splitLinesKeepsEmptyLines() {
        assertEquals(List.of(), JudgeCaseDataService.splitLines(""));
        assertEquals(List.of("a", "", "b"), JudgeCaseDataService.splitLines("a\n\nb"));
    }

    private JudgeCaseConfig config(List<JudgeParameterDefinition> definitions, String outputType) {
        JudgeValueDefinition outputDefinition = new JudgeValueDefinition();
        outputDefinition.setType(outputType);
        JudgeCaseConfig config = new JudgeCaseConfig();
        config.setInputDefinitions(definitions);
        config.setOutputDefinition(outputDefinition);
        return config;
    }

    private JudgeParameterDefinition definition(String name, String type) {
        JudgeParameterDefinition definition = new JudgeParameterDefinition();
        definition.setName(name);
        definition.setType(type);
        return definition;
    }
}
