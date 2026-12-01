package com.hjl.oj.model.dto.question;

import lombok.Data;

import java.util.List;

/**
 * 一道题的输入参数和输出类型（存在题目表的 judgeCase 列）。用例本身存在 question_judge_case 表。
 */
@Data
public class JudgeCaseConfig {

    /**
     * 输入参数定义，顺序就是用例输入里的行序。
     */
    private List<JudgeParameterDefinition> inputDefinitions;

    /**
     * 输出定义。
     */
    private JudgeValueDefinition outputDefinition;
}
