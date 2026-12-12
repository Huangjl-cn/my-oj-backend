package com.hjl.oj.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.QuestionJudgeCaseSaveRequest;
import com.hjl.oj.model.entity.QuestionJudgeCase;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.model.vo.QuestionJudgeCaseVO;
import com.hjl.oj.model.vo.QuestionSubmitCaseVO;

import java.util.List;

/**
 * 判题用例
 */
public interface QuestionJudgeCaseService extends IService<QuestionJudgeCase> {

    /**
     * 一道题最多这么多个用例
     */
    int MAX_CASES = 200;

    /**
     * 单个用例的输入上限
     */
    long MAX_INPUT_BYTES = 8L * 1024 * 1024;

    /**
     * 单个预期输出的上限，和沙箱每个用例的输出上限一样
     */
    long MAX_OUTPUT_BYTES = 1024L * 1024;

    /**
     * 一道题全部用例（输入加预期输出）的上限。每次判题都要把全部输入发给沙箱
     */
    long MAX_TOTAL_BYTES = 16L * 1024 * 1024;

    /**
     * 一道题的全部用例（带内容），按顺序
     */
    List<QuestionJudgeCase> listByQuestionId(long questionId);

    /**
     * 判题用：一道题的全部用例，按顺序，只取 id、输入的指纹（stdinHash）和预期输出，不读输入（一个最多 8MB）；
     * 输入要用时再单独取（{@link #inputOf}）
     */
    List<QuestionJudgeCase> listForJudge(long questionId);

    /**
     * 一个用例的输入（判题时沙箱没缓存，或者要在结果里给出错用例的输入时才取）
     *
     * @throws com.hjl.oj.exception.BusinessException 用例不在了（判题中途题目改过）
     */
    String inputOf(long caseId);

    /**
     * 编辑页用的列表：小用例带全文，大用例只带开头一段和大小
     */
    List<QuestionJudgeCaseVO> listSummaries(long questionId);

    /**
     * 检查要保存的用例，算出要增、改、删哪些。不合格直接抛异常，什么都不改。
     *
     * @param questionId         已有题目的 id；新题目传 null
     * @param config             保存后的参数定义和输出类型
     * @param definitionsChanged 参数定义或输出类型改了：没改内容的旧用例也要按新定义重新检查
     * @param requests           保存后的全部用例，按顺序
     */
    SavePlan plan(Long questionId, JudgeCaseConfig config, boolean definitionsChanged,
                  List<QuestionJudgeCaseSaveRequest> requests);

    /**
     * 执行 plan 算出来的增删改（在调用方的事务里）
     */
    void apply(long questionId, SavePlan plan);

    /**
     * 一次提交出错的用例的全文。用例删了、判题信息里没记下用例时抛 NOT_FOUND；
     * 判题之后内容改过的照样返回，changed 为 true
     */
    QuestionSubmitCaseVO getSubmissionCase(long questionId, JudgeInfo judgeInfo);

    /**
     * 用例内容指纹：输入和预期输出原文的 SHA-256 前 16 位，判题时记下，之后对比就知道用例改过没有
     */
    static String fingerprint(String input, String expectedOutput) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            digest.update(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(expectedOutput.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest.digest()).substring(0, 16);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 统一换行符，去掉末尾的换行
     */
    static String normalizeInput(String input) {
        String text = input.replace("\r\n", "\n").replace('\r', '\n');
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == '\n') {
            end--;
        }
        return text.substring(0, end);
    }

    /**
     * 保存用例要做的增删改
     *
     * @param contentChanged 用例内容、个数或顺序有变化（只改来源、校验标记不算）
     */
    record SavePlan(List<QuestionJudgeCase> inserts, List<QuestionJudgeCase> updates, List<Long> deletes,
                    boolean contentChanged) {
    }
}
