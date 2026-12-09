package com.hjl.oj.judge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.judge.codesandbox.CodeSandbox;
import com.hjl.oj.judge.codesandbox.CodeSandboxFactory;
import com.hjl.oj.judge.codesandbox.CodeSandboxProxy;
import com.hjl.oj.judge.codesandbox.SandboxUnavailableException;
import com.hjl.oj.judge.codesandbox.model.ExecuteCaseRequest;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeRequest;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeResponse;
import com.hjl.oj.judge.queue.SandboxSlots;
import com.hjl.oj.judge.strategy.comparator.JudgeOutputComparator;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.StandardRunRequest;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionJudgeCase;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ExecuteStatusEnum;
import com.hjl.oj.model.enums.JudgeValueTypeEnum;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import com.hjl.oj.model.vo.StandardRunVO;
import com.hjl.oj.service.JudgeCaseDataService;
import com.hjl.oj.service.QuestionJudgeCaseService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 用标程跑用例：生成预期输出，或者和已有的预期输出核对。
 * <p>在后台跑，页面轮询进度。同一时间只跑一个任务；每批用例交给沙箱前先占一个沙箱名额（{@link SandboxSlots}，
 * 和判题共用，先来先得），所以标程运行不会让同时在用沙箱的数量超出上限。用例分批交给沙箱，每批编译一次，
 * 单次调用不会太长。任务放在内存里，半小时后丢掉。
 */
@Service
@Slf4j
public class StandardRunService {

    static final String MODE_GENERATE = "generate";

    static final String MODE_VERIFY = "verify";

    /**
     * 每批最多几个用例
     */
    private static final int CHUNK_CASES = 5;

    /**
     * 每批的输入最多多大（一个用例超过也单独成一批）
     */
    private static final long CHUNK_BYTES = 4L * 1024 * 1024;

    private static final long TASK_TTL_MILLIS = 30 * 60_000L;

    /**
     * 跑完、结果全给了页面以后再留多久（页面没收到可以重拉）
     */
    private static final long DELIVERED_TTL_MILLIS = 60_000L;

    /**
     * 全站同时排着（含正在跑的）最多几个任务：每个任务带着最多 16MB 的用例在内存里等
     */
    static final int MAX_PENDING_TASKS = 3;

    private static final int MAX_CODE_CHARS = 64 * 1024;

    private static final int MESSAGE_CHARS = 300;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "standard-run");
        thread.setDaemon(true);
        return thread;
    });

    private final Map<String, Task> tasks = new ConcurrentHashMap<>();

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Resource
    private QuestionService questionService;

    @Resource
    private QuestionJudgeCaseService questionJudgeCaseService;

    @Resource
    private JudgeCaseDataService judgeCaseDataService;

    @Resource
    private JudgeOutputComparator outputComparator;

    @Resource
    private JudgeManager judgeManager;

    @Resource
    private UserService userService;

    @Resource
    private SandboxSlots sandboxSlots;

    @Value("${codesandbox.type:example}")
    private String type;

    /**
     * 检查请求、取齐用例内容后放进队列
     *
     * @return 任务 id
     */
    public String start(StandardRunRequest request, User user) {
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR);
        String mode = request.getMode();
        ThrowUtils.throwIf(!MODE_GENERATE.equals(mode) && !MODE_VERIFY.equals(mode), ErrorCode.PARAMS_ERROR, "运行方式不对");
        QuestionSubmitLanguageEnum language = QuestionSubmitLanguageEnum.getEnumByValue(request.getLanguage());
        ThrowUtils.throwIf(language == null, ErrorCode.PARAMS_ERROR, "标程的语言不对");
        ThrowUtils.throwIf(StringUtils.isBlank(request.getCode()), ErrorCode.PARAMS_ERROR, "标程代码是空的");
        ThrowUtils.throwIf(request.getCode().length() > MAX_CODE_CHARS, ErrorCode.PARAMS_ERROR, "标程代码太长");
        JudgeCaseConfig config = request.getJudgeCase();
        judgeCaseDataService.validate(config);
        List<StandardRunRequest.StandardRunCase> requestCases = request.getCases();
        ThrowUtils.throwIf(requestCases == null || requestCases.isEmpty(), ErrorCode.PARAMS_ERROR, "没有要跑的用例");
        ThrowUtils.throwIf(requestCases.size() > QuestionJudgeCaseService.MAX_CASES, ErrorCode.PARAMS_ERROR,
                "用例最多 " + QuestionJudgeCaseService.MAX_CASES + " 个");

        Long questionId = request.getQuestionId();
        if (questionId != null) {
            Question question = questionService.getById(questionId);
            ThrowUtils.throwIf(question == null, ErrorCode.NOT_FOUND_ERROR, "题目不存在");
            ThrowUtils.throwIf(!question.getUserId().equals(user.getId()) && !userService.isAdmin(user),
                    ErrorCode.NO_AUTH_ERROR);
        }

        List<RunCase> cases = new ArrayList<>(requestCases.size());
        long totalBytes = 0;
        for (int i = 0; i < requestCases.size(); i++) {
            StandardRunRequest.StandardRunCase requestCase = requestCases.get(i);
            String label = "第 " + (i + 1) + " 个用例";
            ThrowUtils.throwIf(requestCase == null || StringUtils.isBlank(requestCase.getKey()),
                    ErrorCode.PARAMS_ERROR, label + "缺少标识");
            QuestionJudgeCase stored = null;
            if (requestCase.getInput() == null || MODE_VERIFY.equals(mode) && requestCase.getExpectedOutput() == null) {
                if (requestCase.getId() != null) {
                    stored = questionJudgeCaseService.getById(requestCase.getId());
                    ThrowUtils.throwIf(stored == null || !Objects.equals(stored.getQuestionId(), questionId),
                            ErrorCode.PARAMS_ERROR, label + "已经不存在，刷新后再试");
                }
            }
            String input = requestCase.getInput() != null
                    ? QuestionJudgeCaseService.normalizeInput(requestCase.getInput())
                    : stored != null ? stored.getInput() : null;
            ThrowUtils.throwIf(input == null, ErrorCode.PARAMS_ERROR, label + "没有输入");
            String error = judgeCaseDataService.checkInputText(config.getInputDefinitions(), input);
            ThrowUtils.throwIf(error != null, ErrorCode.PARAMS_ERROR, label + "：" + error);
            String expected = null;
            if (MODE_VERIFY.equals(mode)) {
                expected = requestCase.getExpectedOutput() != null ? StringUtils.trimToNull(requestCase.getExpectedOutput())
                        : stored != null ? stored.getExpectedOutput() : null;
            }
            long bytes = input.getBytes(StandardCharsets.UTF_8).length;
            totalBytes += bytes;
            cases.add(new RunCase(requestCase.getKey(), input, expected, bytes));
        }
        ThrowUtils.throwIf(totalBytes > QuestionJudgeCaseService.MAX_TOTAL_BYTES, ErrorCode.PARAMS_ERROR,
                "全部用例的输入加起来超过 16MB");

        Long timeLimit = request.getJudgeConfig() == null || request.getJudgeConfig().getTimeLimit() == null
                || request.getJudgeConfig().getTimeLimit() <= 0
                ? null : judgeManager.sandboxTimeLimit(language, request.getJudgeConfig().getTimeLimit());
        Long memoryLimit = request.getJudgeConfig() == null || request.getJudgeConfig().getMemoryLimit() == null
                || request.getJudgeConfig().getMemoryLimit() <= 0
                ? null : judgeManager.sandboxMemoryLimit(language, request.getJudgeConfig().getMemoryLimit());
        Task task = new Task(UUID.randomUUID().toString(), user.getId(), mode, language.getValue(), request.getCode(),
                config.getOutputDefinition().getType(), timeLimit, memoryLimit, cases);
        synchronized (tasks) {
            dropExpiredTasks();
            boolean userBusy = tasks.values().stream()
                    .anyMatch(other -> other.userId.equals(user.getId()) && !other.finished());
            ThrowUtils.throwIf(userBusy, ErrorCode.SUBMIT_RATE_LIMITED, "你还有一个标程运行没跑完，等它跑完再来");
            long pending = tasks.values().stream().filter(other -> !other.finished()).count();
            ThrowUtils.throwIf(pending >= MAX_PENDING_TASKS, ErrorCode.SUBMIT_RATE_LIMITED, "标程运行排队的人太多，稍后再试");
            tasks.put(task.id, task);
        }
        executor.execute(() -> run(task));
        return task.id;
    }

    /**
     * 任务进度
     *
     * @param from 只要第 from 个之后的结果（页面已经拿到的不再重复给）
     */
    public StandardRunVO get(String taskId, int from, User user) {
        Task task = taskId == null ? null : tasks.get(taskId);
        ThrowUtils.throwIf(task == null || !task.userId.equals(user.getId()), ErrorCode.NOT_FOUND_ERROR,
                "任务不存在或已过期");
        StandardRunVO vo = new StandardRunVO();
        vo.setTaskId(task.id);
        vo.setStatus(task.status);
        vo.setMessage(task.message);
        vo.setTotal(task.total);
        vo.setMaxTime(task.maxTime);
        boolean finished = task.finished();
        synchronized (task.results) {
            vo.setFinished(task.results.size());
            int start = Math.max(0, Math.min(from, task.results.size()));
            vo.setResults(new ArrayList<>(task.results.subList(start, task.results.size())));
        }
        if (finished && task.deliveredAt == 0L) {
            // 跑完的结果全给了：再留一会儿给页面重拉，之后就丢掉（生成的预期输出可能有十几 MB）
            task.deliveredAt = System.currentTimeMillis();
        }
        return vo;
    }

    void run(Task task) {
        task.status = "running";
        try {
            CodeSandbox sandbox = createSandbox();
            List<RunCase> cases = task.cases;
            int next = 0;
            while (next < cases.size()) {
                int end = next;
                long bytes = 0;
                while (end < cases.size() && end - next < CHUNK_CASES
                        && (end == next || bytes + cases.get(end).bytes() <= CHUNK_BYTES)) {
                    bytes += cases.get(end).bytes();
                    end++;
                }
                List<RunCase> chunk = cases.subList(next, end);
                ExecuteCodeRequest request = ExecuteCodeRequest.builder()
                        .code(task.code)
                        .language(task.language)
                        .timeLimit(task.timeLimit)
                        .memoryLimit(task.memoryLimit)
                        .cases(chunk.stream()
                                .map(runCase -> ExecuteCaseRequest.builder().input(runCase.input() + "\n").build())
                                .toList())
                        .build();
                ExecuteCodeResponse response;
                sandboxSlots.acquire();
                try {
                    response = sandbox.executeCode(request);
                } finally {
                    sandboxSlots.release();
                }
                String verdict = response.getJudgeInfo() == null ? null : response.getJudgeInfo().getMessage();
                if (response.getJudgeInfo() != null && response.getJudgeInfo().getTime() != null) {
                    task.maxTime = Math.max(task.maxTime == null ? 0 : task.maxTime, response.getJudgeInfo().getTime());
                }
                List<String> outputs = response.getOutputList() == null ? List.of() : response.getOutputList();
                Integer status = response.getStatus();
                if (ExecuteStatusEnum.ACCEPTED.getValue().equals(status)) {
                    for (int i = 0; i < chunk.size(); i++) {
                        task.add(result(task, chunk.get(i), i < outputs.size() ? outputs.get(i) : null));
                    }
                    next = end;
                } else if (ExecuteStatusEnum.RUNTIME_ERROR.getValue().equals(status)) {
                    // 沙箱在第一个出错的用例停下，它的输出是 outputList 的最后一个
                    int failed = Math.max(0, Math.min(outputs.size(), chunk.size()) - 1);
                    for (int i = 0; i < failed; i++) {
                        task.add(result(task, chunk.get(i), outputs.get(i)));
                    }
                    task.add(failure(chunk.get(failed), describeFailure(verdict)));
                    next += failed + 1;
                } else if (ExecuteStatusEnum.COMPILE_ERROR.getValue().equals(status)) {
                    task.fail("编译错误：" + clip(StringUtils.substringAfter(StringUtils.defaultString(verdict), "\n")));
                    return;
                } else {
                    task.fail("沙箱出错，稍后再试");
                    log.warn("标程运行时沙箱出错，task={}, verdict={}", task.id, verdict);
                    return;
                }
            }
            task.status = "done";
        } catch (SandboxUnavailableException e) {
            log.warn("标程运行时沙箱没给出结果，task={}：{}", task.id, e.getMessage());
            task.fail("沙箱出错，稍后再试");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            task.fail("服务正在停止，稍后再试");
        } catch (BusinessException e) {
            task.fail(e.getMessage());
        } catch (Exception e) {
            log.error("标程运行失败，task={}", task.id, e);
            task.fail("运行失败，稍后再试");
        } finally {
            // 用例内容可能有十几 MB，跑完就不留了
            task.cases = List.of();
        }
    }

    CodeSandbox createSandbox() {
        return new CodeSandboxProxy(CodeSandboxFactory.newInstance(type));
    }

    private StandardRunVO.StandardRunCaseResult result(Task task, RunCase runCase, String output) {
        JsonNode value = outputComparator.parseOutput(output);
        if (!judgeCaseDataService.matches(task.outputType, value)) {
            JudgeValueTypeEnum outputType = JudgeValueTypeEnum.getEnumByValue(task.outputType);
            return failure(runCase, "输出不是" + (outputType == null ? "合法的值" : outputType.getText()) + "："
                    + clip(StringUtils.defaultIfBlank(output, "（没有输出）")));
        }
        StandardRunVO.StandardRunCaseResult result = new StandardRunVO.StandardRunCaseResult();
        result.setKey(runCase.key());
        result.setOk(true);
        try {
            result.setOutput(objectMapper.writeValueAsString(value));
        } catch (Exception e) {
            return failure(runCase, "输出整理失败");
        }
        if (MODE_VERIFY.equals(task.mode) && runCase.expected() != null) {
            String error = judgeCaseDataService.checkValueText(task.outputType, runCase.expected());
            result.setSame(error == null
                    && outputComparator.matchesExpected(task.outputType, judgeCaseDataService.readValue(runCase.expected()), output));
        }
        return result;
    }

    private static StandardRunVO.StandardRunCaseResult failure(RunCase runCase, String message) {
        StandardRunVO.StandardRunCaseResult result = new StandardRunVO.StandardRunCaseResult();
        result.setKey(runCase.key());
        result.setOk(false);
        result.setMessage(message);
        return result;
    }

    /**
     * 沙箱结果第一行是结论，后面是诊断
     */
    private static String describeFailure(String verdict) {
        String text = StringUtils.defaultString(verdict);
        String first = StringUtils.substringBefore(text, "\n").trim();
        String detail = clip(StringUtils.substringAfter(text, "\n").trim());
        String head = switch (first) {
            case "Time Limit Exceeded" -> "超时";
            case "Memory Limit Exceeded" -> "内存超限";
            case "Output Limit Exceeded" -> "输出超过 1MB";
            default -> "运行出错";
        };
        return detail.isEmpty() ? head : head + "：" + detail;
    }

    private static String clip(String text) {
        String trimmed = StringUtils.defaultString(text).trim();
        return trimmed.length() <= MESSAGE_CHARS ? trimmed : trimmed.substring(0, MESSAGE_CHARS) + "…";
    }

    private void dropExpiredTasks() {
        long now = System.currentTimeMillis();
        tasks.values().removeIf(task -> now - task.createdAt > TASK_TTL_MILLIS
                || task.deliveredAt > 0L && now - task.deliveredAt > DELIVERED_TTL_MILLIS);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    /**
     * 要跑的一个用例
     *
     * @param expected 核对时的预期输出，没有为 null
     */
    record RunCase(String key, String input, String expected, long bytes) {
    }

    static final class Task {

        final String id;
        final Long userId;
        final String mode;
        final String language;
        final String code;
        final String outputType;
        final Long timeLimit;
        final Long memoryLimit;
        final int total;
        final long createdAt = System.currentTimeMillis();
        final List<StandardRunVO.StandardRunCaseResult> results = Collections.synchronizedList(new ArrayList<>());
        volatile List<RunCase> cases;
        volatile String status = "waiting";
        volatile String message;
        volatile Long maxTime;
        /**
         * 跑完以后第一次把全部结果给页面的时间，0 表示还没有
         */
        volatile long deliveredAt;

        Task(String id, Long userId, String mode, String language, String code, String outputType, Long timeLimit,
             Long memoryLimit, List<RunCase> cases) {
            this.id = id;
            this.userId = userId;
            this.mode = mode;
            this.language = language;
            this.code = code;
            this.outputType = outputType;
            this.timeLimit = timeLimit;
            this.memoryLimit = memoryLimit;
            this.cases = cases;
            this.total = cases.size();
        }

        void add(StandardRunVO.StandardRunCaseResult result) {
            results.add(result);
        }

        void fail(String reason) {
            message = reason;
            status = "failed";
        }

        boolean finished() {
            return "done".equals(status) || "failed".equals(status);
        }
    }
}
