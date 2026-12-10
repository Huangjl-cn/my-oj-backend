package com.hjl.oj.model.dto.question;

import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 更新请求
 */
@Data
public class QuestionUpdateRequest implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;
    /**
     * id
     */
    private Long id;
    /**
     * 标题
     */
    private String title;
    /**
     * 内容
     */
    private String content;
    /**
     * 标签列表（json 数组）
     */
    private List<String> tags;
    /**
     * 题目答案
     */
    private String answer;
    /**
     * 输入参数定义和输出类型
     */
    private JudgeCaseConfig judgeCase;
    /**
     * 判题配置
     */
    private JudgeConfig judgeConfig;

    /**
     * 各语言初始代码模板，未传时不修改已有模板
     */
    private List<QuestionStarterCodeSaveRequest> starterCodeList;

    /**
     * 判题用例，按顺序；改了输入参数定义或输出类型时必须一起传
     */
    @ToString.Exclude
    private List<QuestionJudgeCaseSaveRequest> judgeCases;

    /**
     * 标程的语言，不填就是没有标程
     */
    private String standardLanguage;

    /**
     * 标程代码
     */
    private String standardCode;
}
