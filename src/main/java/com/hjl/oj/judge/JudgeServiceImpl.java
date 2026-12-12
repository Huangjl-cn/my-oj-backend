package com.hjl.oj.judge;

import cn.hutool.json.JSONUtil;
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
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.judge.queue.SandboxFailedEvent;
import com.hjl.oj.judge.strategy.model.JudgeContext;
import com.hjl.oj.judge.strategy.model.JudgeTestCase;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeConfig;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionJudgeCase;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.enums.ExecuteStatusEnum;
import com.hjl.oj.model.enums.JudgeInfoMessageEnum;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import com.hjl.oj.model.enums.QuestionSubmitStatusEnum;
import com.hjl.oj.service.JudgeCaseDataService;
import com.hjl.oj.service.QuestionJudgeCaseService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.QuestionSubmitService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@Slf4j
public class JudgeServiceImpl implements JudgeService {

    @Resource
    private QuestionService questionService;

    @Resource
    private QuestionSubmitService questionSubmitService;

    @Resource
    private JudgeManager judgeManager;

    @Resource
    private JudgeCaseDataService judgeCaseDataService;

    @Resource
    private QuestionJudgeCaseService questionJudgeCaseService;

    @Resource
    private ApplicationEventPublisher eventPublisher;

    @Value("${codesandbox.type:example}")
    private String type;

    /**
     * 一个提交最多派几次（沙箱没给出结果退回排队、判题卡死回收都算一次）
     */
    @Value("${judge.queue.max-attempts:3}")
    private int maxAttempts;

    @Override
    public JudgeOutcome processSubmission(long questionSubmitId) {
        if (!questionSubmitService.claimWaitingSubmission(questionSubmitId)) {
            // 多实例部署或重复派发时的正常竞争：任务已被其他判题线程抢占，静默跳过
            log.debug("提交已被其他判题任务处理，跳过，questionSubmitId={}", questionSubmitId);
            return JudgeOutcome.SKIPPED;
        }
        return judgeClaimed(questionSubmitId);
    }

    @Override
    public JudgeOutcome judgeClaimed(long questionSubmitId) {
        QuestionSubmit questionSubmit;
        try {
            questionSubmit = questionSubmitService.getById(questionSubmitId);
        } catch (RuntimeException e) {
            // 读不到就判不了；提交还是 RUNNING，由卡死回收重新排队
            log.error("读取提交失败，questionSubmitId={}", questionSubmitId, e);
            return JudgeOutcome.FAILED;
        }
        if (questionSubmit == null
                || !QuestionSubmitStatusEnum.RUNNING.getValue().equals(questionSubmit.getStatus())) {
            log.debug("提交不存在或不在判题中，跳过，questionSubmitId={}", questionSubmitId);
            return JudgeOutcome.SKIPPED;
        }
        try {
            runJudgePipeline(questionSubmitId, questionSubmit);
            return JudgeOutcome.COMPLETED;
        } catch (SandboxUnavailableException e) {
            // 先让调度器暂停，再退回排队：反过来的话，这中间空出来的名额会立刻又领走这个提交
            eventPublisher.publishEvent(new SandboxFailedEvent(questionSubmitId));
            int attempts = questionSubmit.getJudgeAttempts() == null ? 1 : questionSubmit.getJudgeAttempts();
            if (attempts < maxAttempts) {
                boolean requeued = questionSubmitService.requeueRunningSubmission(questionSubmitId);
                log.warn("沙箱没给出结果，提交退回排队（已派 {} 次{}），questionSubmitId={}：{}", attempts,
                        requeued ? "" : "，退回失败，等卡死回收", questionSubmitId, e.getMessage());
                return JudgeOutcome.REQUEUED;
            }
            JudgeInfo judgeInfo = new JudgeInfo();
            judgeInfo.setMessage(JudgeInfoMessageEnum.SYSTEM_ERROR.getValue()
                    + "\n判题服务暂时不可用，试了 " + attempts + " 次都没有结果，请稍后重新提交");
            markFailed(questionSubmit, JSONUtil.toJsonStr(judgeInfo));
            log.error("沙箱一直没给出结果，提交判为系统错误（已派 {} 次），questionSubmitId={}：{}",
                    attempts, questionSubmitId, e.getMessage());
            return JudgeOutcome.GAVE_UP;
        } catch (Throwable e) {
            // 包括 StackOverflowError 这类 Error：不判失败的话提交会一直是 RUNNING，被卡死回收后再判、再出错
            markFailed(questionSubmit);
            log.error("判题失败，questionSubmitId={}", questionSubmitId, e);
            return JudgeOutcome.FAILED;
        }
    }

    @Override
    public boolean sandboxAvailable() {
        try {
            return createSandbox().isAvailable();
        } catch (RuntimeException e) {
            log.warn("沙箱探活出错：{}", e.getMessage());
            return false;
        }
    }

    private void runJudgePipeline(long questionSubmitId, QuestionSubmit questionSubmit) {
        Question question = questionService.getById(questionSubmit.getQuestionId());
        if (question == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "题目不存在");
        }
        // 2）调用沙箱，获取执行结果
        CodeSandbox codeSandbox = createSandbox();
        //为代码执行请求设置参数
        String language = questionSubmit.getLanguage();
        String code = questionSubmit.getCode();
        String judgeCaseStr = question.getJudgeCase();
        JudgeCaseConfig judgeCaseConfig = judgeCaseDataService.deserialize(judgeCaseStr);
        judgeCaseDataService.validate(judgeCaseConfig);
        // 不读输入：判题请求只带输入的指纹，沙箱缓存着输入；要用时再取，见 JudgeTestCase
        List<QuestionJudgeCase> storedCases = questionJudgeCaseService.listForJudge(question.getId());
        ThrowUtils.throwIf(storedCases.isEmpty(), ErrorCode.SYSTEM_ERROR, "题目没有判题用例");
        List<JudgeTestCase> judgeCases = storedCases.stream()
                .map(stored -> {
                    long caseId = stored.getId();
                    String expectedText = stored.getExpectedOutput();
                    // 比较到这个用例时才解析，见 JudgeTestCase
                    return new JudgeTestCase(caseId, () -> questionJudgeCaseService.inputOf(caseId),
                            stored.getStdinHash(), expectedText, () -> judgeCaseDataService.readValue(expectedText));
                })
                .toList();
        ExecuteCodeRequest executeCodeRequest = ExecuteCodeRequest.builder()
                .code(code)
                .language(language)
                .cases(judgeCases.stream().map(JudgeServiceImpl::sandboxCase).toList())
                .timeLimit(sandboxTimeLimit(question, language))
                .memoryLimit(sandboxMemoryLimit(question, language))
                .build();
        //调用代码沙箱执行代码，获取结果（没给出执行结果时抛 SandboxUnavailableException）
        ExecuteCodeResponse executeCodeResponse = codeSandbox.executeCode(executeCodeRequest);
        if (!isCountableExecutionStatus(executeCodeResponse.getStatus())) {
            throw new SandboxUnavailableException("沙箱没有给出执行结果，status=" + executeCodeResponse.getStatus());
        }
        List<String> outputList = executeCodeResponse.getOutputList();
        JudgeContext judgeContext = new JudgeContext();
        // 执行状态码
        judgeContext.setExecuteStatus(executeCodeResponse.getStatus());
        judgeContext.setJudgeInfo(executeCodeResponse.getJudgeInfo());
        judgeContext.setOutputList(outputList);
        judgeContext.setJudgeCaseConfig(judgeCaseConfig);
        judgeContext.setJudgeCases(judgeCases);
        judgeContext.setQuestion(question);
        judgeContext.setQuestionSubmit(questionSubmit);
        //根据语言属性来获取执行哪个判题策略
        JudgeInfo judgeInfo = judgeManager.applyStrategy(judgeContext);
        // 结果列（是否通过、用时、内存、结果分类）和每人每题的状态由 finishSubmission 按判题信息算好一起写
        questionSubmitService.completeSubmissionAndUpdateStats(questionSubmit, JSONUtil.toJsonStr(judgeInfo));
    }

    /**
     * 交给沙箱的一个用例：有指纹的只带指纹（沙箱缓存着输入，没缓存时 RemoteCodeSandbox 取原文补发），没有的带原文。
     * 标准输入是用例的 input 加末尾换行，指纹也是按它算的（用例表的生成列 stdinHash）
     */
    static ExecuteCaseRequest sandboxCase(JudgeTestCase judgeCase) {
        if (judgeCase.stdinHash() == null) {
            return ExecuteCaseRequest.builder().input(judgeCase.input() + "\n").build();
        }
        return ExecuteCaseRequest.builder()
                .inputHash(judgeCase.stdinHash())
                .inputSource(() -> judgeCase.input() + "\n")
                .build();
    }

    /**
     * 工厂按 codesandbox.type 选实现，再包一层代理（DEBUG 级别记录请求和响应）
     */
    CodeSandbox createSandbox() {
        return new CodeSandboxProxy(CodeSandboxFactory.newInstance(type));
    }

    /**
     * 用户代码容器的内存上限（KB）：题目的内存限制加上语言补偿，夹在 64MB 到 256MB 之间；题目没配时不传，用沙箱默认值
     */
    private Long sandboxMemoryLimit(Question question, String language) {
        QuestionSubmitLanguageEnum languageEnum = QuestionSubmitLanguageEnum.getEnumByValue(language);
        if (languageEnum == null || StringUtils.isBlank(question.getJudgeConfig())) {
            return null;
        }
        Long memoryLimit = JSONUtil.toBean(question.getJudgeConfig(), JudgeConfig.class).getMemoryLimit();
        if (memoryLimit == null || memoryLimit <= 0L) {
            return null;
        }
        return judgeManager.sandboxMemoryLimit(languageEnum, memoryLimit);
    }

    /**
     * 沙箱每个用例的 CPU 时间上限；题目没配时间限制时不传，用沙箱默认值
     */
    private Long sandboxTimeLimit(Question question, String language) {
        QuestionSubmitLanguageEnum languageEnum = QuestionSubmitLanguageEnum.getEnumByValue(language);
        if (languageEnum == null || StringUtils.isBlank(question.getJudgeConfig())) {
            return null;
        }
        Long timeLimit = JSONUtil.toBean(question.getJudgeConfig(), JudgeConfig.class).getTimeLimit();
        if (timeLimit == null || timeLimit <= 0L) {
            return null;
        }
        long limit = judgeManager.sandboxTimeLimit(languageEnum, timeLimit);
        return limit > 0L ? limit : null;
    }

    private void markFailed(QuestionSubmit questionSubmit) {
        JudgeInfo judgeInfo = new JudgeInfo();
        judgeInfo.setMessage(JudgeInfoMessageEnum.SYSTEM_ERROR.getValue());
        markFailed(questionSubmit, JSONUtil.toJsonStr(judgeInfo));
    }

    private void markFailed(QuestionSubmit questionSubmit, String judgeInfoJson) {
        try {
            boolean updated = questionSubmitService.finishSubmission(
                    questionSubmit, QuestionSubmitStatusEnum.FAILED, judgeInfoJson);
            if (!updated) {
                log.warn("判题失败状态未更新，questionSubmitId={}", questionSubmit.getId());
            }
        } catch (Exception updateException) {
            log.error("判题失败状态更新异常，questionSubmitId={}", questionSubmit.getId(), updateException);
        }
    }

    private boolean isCountableExecutionStatus(Integer executeStatus) {
        return ExecuteStatusEnum.ACCEPTED.getValue().equals(executeStatus)
                || ExecuteStatusEnum.COMPILE_ERROR.getValue().equals(executeStatus)
                || ExecuteStatusEnum.RUNTIME_ERROR.getValue().equals(executeStatus);
    }
}
