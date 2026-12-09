package com.hjl.oj.judge;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.judge.codesandbox.CodeSandbox;
import com.hjl.oj.judge.codesandbox.SandboxUnavailableException;
import com.hjl.oj.judge.codesandbox.model.ExecuteCaseRequest;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeResponse;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.judge.queue.SandboxSlots;
import com.hjl.oj.judge.strategy.comparator.JudgeOutputComparator;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import com.hjl.oj.model.dto.question.JudgeValueDefinition;
import com.hjl.oj.model.dto.question.StandardRunRequest;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ExecuteStatusEnum;
import com.hjl.oj.model.vo.StandardRunVO;
import com.hjl.oj.service.JudgeCaseDataService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StandardRunServiceTest {

    private final User user = user(1L);

    /**
     * 假沙箱：每个用例的输出就是输入的第一行；输入 -1 的用例运行出错，-2 的超时
     */
    private final AtomicInteger sandboxCalls = new AtomicInteger();

    private CodeSandbox sandbox = request -> {
        sandboxCalls.incrementAndGet();
        List<String> outputs = new ArrayList<>();
        for (ExecuteCaseRequest executeCase : request.getCases()) {
            String line = executeCase.getInput().lines().findFirst().orElse("");
            outputs.add(line);
            if (line.equals("-1") || line.equals("-2")) {
                return response(ExecuteStatusEnum.RUNTIME_ERROR, outputs,
                        line.equals("-1") ? "Runtime Error\nIndexError: list index out of range" : "Time Limit Exceeded\nCPU time exceeded 1000 ms");
            }
        }
        return response(ExecuteStatusEnum.ACCEPTED, outputs, "Accepted");
    };

    private StandardRunService service;

    private SandboxSlots slots;

    @BeforeEach
    void setUp() {
        service = new StandardRunService() {
            @Override
            CodeSandbox createSandbox() {
                return sandbox;
            }
        };
        ObjectMapper objectMapper = new ObjectMapper();
        JudgeCaseDataService dataService = new JudgeCaseDataService();
        ReflectionTestUtils.setField(dataService, "objectMapper", objectMapper);
        ReflectionTestUtils.setField(service, "judgeCaseDataService", dataService);
        ReflectionTestUtils.setField(service, "outputComparator", new JudgeOutputComparator(objectMapper, dataService));
        slots = new SandboxSlots(1);
        ReflectionTestUtils.setField(service, "sandboxSlots", slots);
    }

    @AfterEach
    void tearDown() {
        service.shutdown();
    }

    @Test
    void generatesOutputsInChunksAndSkipsFailedCases() throws Exception {
        List<StandardRunRequest.StandardRunCase> cases = new ArrayList<>();
        for (int i = 1; i <= 7; i++) {
            cases.add(runCase("c" + i, i == 2 ? "-1" : String.valueOf(i), null));
        }

        StandardRunVO done = await(service.start(request("generate", "INTEGER", cases), user));

        assertEquals("done", done.getStatus());
        assertEquals(7, done.getFinished());
        assertEquals(2, sandboxCalls.get(), "5 个一批；第 2 个出错后从第 3 个接着跑，剩下 5 个正好一批");
        StandardRunVO.StandardRunCaseResult first = find(done, "c1");
        assertTrue(first.getOk());
        assertEquals("1", first.getOutput());
        StandardRunVO.StandardRunCaseResult failed = find(done, "c2");
        assertFalse(failed.getOk());
        assertEquals("运行出错：IndexError: list index out of range", failed.getMessage());
        assertEquals("7", find(done, "c7").getOutput());
    }

    @Test
    void verifyComparesWithTheExpectedOutput() throws Exception {
        StandardRunVO done = await(service.start(request("verify", "INTEGER", List.of(
                runCase("same", "5", "5"), runCase("diff", "5", "6"), runCase("none", "5", null),
                runCase("slow", "-2", "1"))), user));

        assertTrue(find(done, "same").getSame());
        assertFalse(find(done, "diff").getSame());
        assertNull(find(done, "none").getSame());
        assertEquals("超时：CPU time exceeded 1000 ms", find(done, "slow").getMessage());
    }

    @Test
    void outputsOfTheWrongTypeFail() throws Exception {
        StandardRunVO done = await(service.start(request("generate", "STRING", List.of(runCase("a", "5", null))), user));

        assertEquals("输出不是字符串：5", find(done, "a").getMessage());
    }

    @Test
    void compileErrorsFailTheWholeTask() throws Exception {
        sandbox = request -> response(ExecuteStatusEnum.COMPILE_ERROR, List.of(), "Compile Error\nMain.java:1: error");

        StandardRunVO done = await(service.start(request("generate", "INTEGER", List.of(runCase("a", "5", null))), user));

        assertEquals("failed", done.getStatus());
        assertEquals("编译错误：Main.java:1: error", done.getMessage());
    }

    @Test
    void sandboxFailuresFailTheTaskWithAHint() throws Exception {
        sandbox = request -> {
            throw new SandboxUnavailableException("沙箱返回 HTTP 503");
        };

        StandardRunVO done = await(service.start(request("generate", "INTEGER", List.of(runCase("a", "5", null))), user));

        assertEquals("failed", done.getStatus());
        assertEquals("沙箱出错，稍后再试", done.getMessage());
        assertEquals(1, slots.available(), "出错也要还名额");
    }

    @Test
    void eachChunkWaitsForASandboxSlotSharedWithJudging() throws Exception {
        // 判题占着唯一的名额：标程运行等着，不调沙箱
        assertTrue(slots.tryAcquire());
        String taskId = service.start(request("generate", "INTEGER", List.of(runCase("a", "5", null))), user);
        Thread.sleep(200);
        assertEquals(0, sandboxCalls.get());

        slots.release();
        StandardRunVO done = await(taskId);
        assertEquals("done", done.getStatus());
        assertEquals(1, sandboxCalls.get());
        assertEquals(1, slots.available());
    }

    @Test
    void oneUnfinishedTaskPerUserAndAFewSiteWide() throws Exception {
        // 判题占着唯一的名额，任务都跑不完
        assertTrue(slots.tryAcquire());
        List<StandardRunRequest.StandardRunCase> one = List.of(runCase("a", "5", null));
        String first = service.start(request("generate", "INTEGER", one), user);

        BusinessException busy = assertThrows(BusinessException.class,
                () -> service.start(request("generate", "INTEGER", one), user));
        assertEquals("你还有一个标程运行没跑完，等它跑完再来", busy.getMessage());

        List<String> others = new ArrayList<>();
        for (long id = 2; id <= StandardRunService.MAX_PENDING_TASKS; id++) {
            others.add(service.start(request("generate", "INTEGER", one), user(id)));
        }
        BusinessException full = assertThrows(BusinessException.class,
                () -> service.start(request("generate", "INTEGER", one), user(99L)));
        assertEquals("标程运行排队的人太多，稍后再试", full.getMessage());

        slots.release();
        assertEquals("done", await(first).getStatus());
        // 跑完了就能再来
        assertEquals("done", await(service.start(request("generate", "INTEGER", one), user)).getStatus());
    }

    @Test
    void badRequestsAndOtherUsersTasksAreRejected() throws Exception {
        assertThrows(BusinessException.class,
                () -> service.start(request("generate", "INTEGER", List.of(runCase("a", "x", null))), user));
        String taskId = service.start(request("generate", "INTEGER", List.of(runCase("a", "5", null))), user);
        assertThrows(BusinessException.class, () -> service.get(taskId, 0, user(2L)));
        await(taskId);
        assertEquals(0, service.get(taskId, 1, user).getResults().size(), "from 之前的结果不再重复给");
    }

    private StandardRunVO await(String taskId) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            StandardRunVO vo = service.get(taskId, 0, user);
            if ("done".equals(vo.getStatus()) || "failed".equals(vo.getStatus())) {
                return vo;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("任务没跑完");
    }

    private static StandardRunVO.StandardRunCaseResult find(StandardRunVO vo, String key) {
        return vo.getResults().stream().filter(result -> result.getKey().equals(key)).findFirst().orElseThrow();
    }

    private static StandardRunRequest request(String mode, String outputType, List<StandardRunRequest.StandardRunCase> cases) {
        JudgeParameterDefinition definition = new JudgeParameterDefinition();
        definition.setName("x");
        definition.setType("INTEGER");
        JudgeValueDefinition output = new JudgeValueDefinition();
        output.setType(outputType);
        JudgeCaseConfig config = new JudgeCaseConfig();
        config.setInputDefinitions(List.of(definition));
        config.setOutputDefinition(output);
        StandardRunRequest request = new StandardRunRequest();
        request.setMode(mode);
        request.setLanguage("python");
        request.setCode("print(input())");
        request.setJudgeCase(config);
        request.setCases(cases);
        return request;
    }

    private static StandardRunRequest.StandardRunCase runCase(String key, String input, String expected) {
        StandardRunRequest.StandardRunCase runCase = new StandardRunRequest.StandardRunCase();
        runCase.setKey(key);
        runCase.setInput(input);
        runCase.setExpectedOutput(expected);
        return runCase;
    }

    private static ExecuteCodeResponse response(ExecuteStatusEnum status, List<String> outputs, String message) {
        JudgeInfo judgeInfo = new JudgeInfo();
        judgeInfo.setMessage(message);
        judgeInfo.setTime(12L);
        ExecuteCodeResponse response = new ExecuteCodeResponse();
        response.setStatus(status.getValue());
        response.setOutputList(outputs);
        response.setJudgeInfo(judgeInfo);
        return response;
    }

    private static User user(long id) {
        User user = new User();
        user.setId(id);
        return user;
    }
}
