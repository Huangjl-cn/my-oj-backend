package com.hjl.oj.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.QuestionJudgeCaseSaveRequest;
import com.hjl.oj.model.entity.QuestionJudgeCase;
import com.hjl.oj.model.vo.QuestionJudgeCaseVO;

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
