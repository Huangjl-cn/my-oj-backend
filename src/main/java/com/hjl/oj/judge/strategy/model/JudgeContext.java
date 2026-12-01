package com.hjl.oj.judge.strategy.model;

import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionSubmit;
import lombok.Data;

import java.util.List;

/**
 * 上下文（用于定义在策略中传递的参数）
 */
@Data
public class JudgeContext {
    private Integer executeStatus;

    private JudgeInfo judgeInfo;

    private List<String> outputList;

    private JudgeCaseConfig judgeCaseConfig;

    /**
     * 用例，顺序和 outputList 一致
     */
    private List<JudgeTestCase> judgeCases;

    private Question question;

    private QuestionSubmit questionSubmit;

}
