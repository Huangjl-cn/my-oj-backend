package com.hjl.oj.judge.codesandbox.model;

import lombok.Data;

/**
 * 题目判题信息
 */
@Data
public class JudgeInfo {
    /**
     * 程序执行信息
     */
    private String message;
    /**
     * 消耗内存（KB）
     */
    private Long memory;
    /**
     * 消耗时间（ms）
     */
    private Long time;
    /**
     * 没通过时出错的是第几个用例（从 1 开始）；沙箱返回的判题信息里没有
     */
    private Integer caseIndex;
    /**
     * 出错用例的 id
     */
    private Long caseId;
    /**
     * 出错用例当时的内容指纹，之后改过就对不上
     */
    private String caseHash;
    /**
     * 判题信息里的输入或预期输出只显示了开头（可以下载全文）
     */
    private Boolean caseTruncated;
}
