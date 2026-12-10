package com.hjl.oj.model.dto.questionsubmit;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 某个用户判完的提交按结果分类（question_submit.verdict）分组的次数（服务端内部使用）
 */
@Data
public class VerdictCountRow implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Verdict 的名字（ACCEPTED、WRONG_ANSWER……）
     */
    private String verdict;

    private Long submitCount;
}
