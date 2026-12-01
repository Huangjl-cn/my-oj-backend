package com.hjl.oj.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.mapper.QuestionJudgeCaseMapper;
import com.hjl.oj.mapper.QuestionJudgeCaseMapper.JudgeCaseSize;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import com.hjl.oj.model.dto.question.JudgeValueDefinition;
import com.hjl.oj.model.dto.question.QuestionJudgeCaseSaveRequest;
import com.hjl.oj.model.entity.QuestionJudgeCase;
import com.hjl.oj.model.vo.QuestionSubmitCaseVO;
import com.hjl.oj.service.JudgeCaseDataService;
import com.hjl.oj.service.QuestionJudgeCaseService;
import com.hjl.oj.service.QuestionJudgeCaseService.SavePlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuestionJudgeCaseServiceImplTest {

    private static final long QUESTION_ID = 9L;

    private final QuestionJudgeCaseMapper mapper = mock(QuestionJudgeCaseMapper.class);

    private final QuestionJudgeCaseServiceImpl service = new QuestionJudgeCaseServiceImpl();

    private final JudgeCaseConfig twoSum = config(List.of(definition("nums", "INTEGER_ARRAY"),
            definition("target", "INTEGER")), "INTEGER_ARRAY");

    @BeforeEach
    void setUp() {
        JudgeCaseDataService dataService = new JudgeCaseDataService();
        ReflectionTestUtils.setField(dataService, "objectMapper", new ObjectMapper());
        ReflectionTestUtils.setField(service, "judgeCaseDataService", dataService);
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
    }

    @Test
    void newCasesNeedInputAndExpectedOutput() {
        SavePlan plan = service.plan(null, twoSum, true, List.of(request(null, "[2,7,11,15]\r\n9\n", "[0,1]")));

        assertEquals(1, plan.inserts().size());
        assertEquals("[2,7,11,15]\n9", plan.inserts().getFirst().getInput());
        assertEquals(0, plan.inserts().getFirst().getSortOrder());
        assertEquals("manual", plan.inserts().getFirst().getInputSource());
        assertTrue(plan.contentChanged());

        assertMessage("第 1 个用例缺少输入或预期输出",
                () -> service.plan(null, twoSum, true, List.of(request(null, "[1]\n1", null))));
        assertMessage("至少要有一个用例", () -> service.plan(null, twoSum, true, List.of()));
    }

    @Test
    void badCasesAreRejectedWithTheirPosition() {
        assertMessage("第 2 个用例：nums 第 3 个元素不是整数", () -> service.plan(null, twoSum, true, List.of(
                request(null, "[1]\n1", "[0]"), request(null, "[1,2,3.5]\n1", "[0]"))));
        assertMessage("第 1 个用例：输入有 1 行，应为 2 行（一行一个参数）",
                () -> service.plan(null, twoSum, true, List.of(request(null, "[1]", "[0]"))));
        assertMessage("第 1 个用例：预期输出要写成数组",
                () -> service.plan(null, twoSum, true, List.of(request(null, "[1]\n1", "0"))));
        QuestionJudgeCaseSaveRequest standardInput = request(null, "[1]\n1", "[0]");
        standardInput.setInputSource("standard");
        assertMessage("第 1 个用例的来源不对", () -> service.plan(null, twoSum, true, List.of(standardInput)));
    }

    @Test
    void unchangedCasesOnlyCarryTheirIdAndDoNotCountAsChanges() {
        when(mapper.listSizes(QUESTION_ID)).thenReturn(List.of(size(1L, 0, 10, 5), size(2L, 1, 10, 5)));

        SavePlan same = service.plan(QUESTION_ID, twoSum, false, List.of(request(1L, null, null), request(2L, null, null)));
        assertFalse(same.contentChanged());
        assertNull(same.updates().getFirst().getInput());
        assertTrue(same.deletes().isEmpty());

        SavePlan reordered = service.plan(QUESTION_ID, twoSum, false,
                List.of(request(2L, null, null), request(1L, null, null)));
        assertTrue(reordered.contentChanged());

        SavePlan dropped = service.plan(QUESTION_ID, twoSum, false, List.of(request(1L, null, null)));
        assertEquals(List.of(2L), dropped.deletes());
        assertTrue(dropped.contentChanged());

        assertMessage("第 1 个用例已经不存在，刷新后再试",
                () -> service.plan(QUESTION_ID, twoSum, false, List.of(request(3L, null, null))));
    }

    @Test
    void changedDefinitionsRecheckStoredCases() {
        when(mapper.listSizes(QUESTION_ID)).thenReturn(List.of(size(1L, 0, 10, 5)));
        QuestionJudgeCase stored = new QuestionJudgeCase();
        stored.setId(1L);
        stored.setInput("[2,7]\n9");
        stored.setExpectedOutput("[0,1]");
        when(mapper.selectById(1L)).thenReturn(stored);
        JudgeCaseConfig stringTarget = config(List.of(definition("nums", "INTEGER_ARRAY"),
                definition("target", "STRING")), "INTEGER_ARRAY");

        assertMessage("第 1 个用例：target 不是字符串（要带双引号）",
                () -> service.plan(QUESTION_ID, stringTarget, true, List.of(request(1L, null, null))));
        verify(mapper).selectById(1L);
    }

    @Test
    void sizesAreLimited() {
        String bigArray = "[" + "1,".repeat(4_200_000) + "1]";
        assertMessage("第 1 个用例的输入超过 8MB",
                () -> service.plan(null, twoSum, true, List.of(request(null, bigArray + "\n1", "[0]"))));

        when(mapper.listSizes(QUESTION_ID)).thenReturn(List.of(size(1L, 0, 8_000_000, 5), size(2L, 1, 8_000_000, 5)));
        String oneMore = "[" + "1,".repeat(400_000) + "1]\n1";
        assertMessage("全部用例加起来超过 16MB", () -> service.plan(QUESTION_ID, twoSum, false, List.of(
                request(1L, null, null), request(2L, null, null), request(null, oneMore, "[0]"))));
    }

    @Test
    void submissionCaseTellsWhetherItChangedSinceJudging() {
        QuestionJudgeCase stored = new QuestionJudgeCase();
        stored.setId(5L);
        stored.setQuestionId(QUESTION_ID);
        stored.setInput("[2,7]\n9");
        stored.setExpectedOutput("[0,1]");
        when(mapper.selectById(5L)).thenReturn(stored);
        QuestionJudgeCase first = new QuestionJudgeCase();
        first.setId(4L);
        QuestionJudgeCase second = new QuestionJudgeCase();
        second.setId(5L);
        when(mapper.selectList(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(first, second));
        JudgeInfo judgeInfo = new JudgeInfo();
        judgeInfo.setCaseIndex(1);
        judgeInfo.setCaseId(5L);
        judgeInfo.setCaseHash(QuestionJudgeCaseService.fingerprint("[2,7]\n9", "[0,1]"));

        QuestionSubmitCaseVO same = service.getSubmissionCase(QUESTION_ID, judgeInfo);
        assertFalse(same.getChanged());
        assertEquals(1, same.getCaseIndex());
        assertEquals(2, same.getCurrentIndex());
        assertEquals("[2,7]\n9", same.getInput());

        stored.setExpectedOutput("[1,0]");
        assertTrue(service.getSubmissionCase(QUESTION_ID, judgeInfo).getChanged());

        assertMessage("这个用例已经删掉了", () -> service.getSubmissionCase(QUESTION_ID + 1, judgeInfo));
        judgeInfo.setCaseId(6L);
        assertMessage("这个用例已经删掉了", () -> service.getSubmissionCase(QUESTION_ID, judgeInfo));
        assertMessage("这次提交没有记下出错的用例", () -> service.getSubmissionCase(QUESTION_ID, new JudgeInfo()));
    }

    @Test
    void fingerprintsDifferWhenContentDiffers() {
        assertEquals(16, QuestionJudgeCaseService.fingerprint("1", "2").length());
        assertEquals(QuestionJudgeCaseService.fingerprint("1", "2"), QuestionJudgeCaseService.fingerprint("1", "2"));
        assertFalse(QuestionJudgeCaseService.fingerprint("1", "2").equals(QuestionJudgeCaseService.fingerprint("12", "")));
    }

    @Test
    void inputIsNormalized() {
        assertEquals("a\nb", QuestionJudgeCaseService.normalizeInput("a\r\nb\r\n\n"));
        assertEquals("", QuestionJudgeCaseService.normalizeInput("\n"));
    }

    private static void assertMessage(String message, org.junit.jupiter.api.function.Executable executable) {
        assertEquals(message, assertThrows(BusinessException.class, executable).getMessage());
    }

    private static QuestionJudgeCaseSaveRequest request(Long id, String input, String expected) {
        QuestionJudgeCaseSaveRequest request = new QuestionJudgeCaseSaveRequest();
        request.setId(id);
        request.setInput(input);
        request.setExpectedOutput(expected);
        return request;
    }

    private static JudgeCaseSize size(long id, int order, long inputBytes, long outputBytes) {
        JudgeCaseSize size = new JudgeCaseSize();
        size.setId(id);
        size.setSortOrder(order);
        size.setInputBytes(inputBytes);
        size.setOutputBytes(outputBytes);
        return size;
    }

    private static JudgeCaseConfig config(List<JudgeParameterDefinition> definitions, String outputType) {
        JudgeValueDefinition outputDefinition = new JudgeValueDefinition();
        outputDefinition.setType(outputType);
        JudgeCaseConfig config = new JudgeCaseConfig();
        config.setInputDefinitions(definitions);
        config.setOutputDefinition(outputDefinition);
        return config;
    }

    private static JudgeParameterDefinition definition(String name, String type) {
        JudgeParameterDefinition definition = new JudgeParameterDefinition();
        definition.setName(name);
        definition.setType(type);
        return definition;
    }
}
