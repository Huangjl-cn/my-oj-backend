package com.hjl.oj.model.dto.question;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 保存题目时的一个用例。列表顺序就是用例顺序，列表里没有的旧用例会被删掉。
 */
@Data
public class QuestionJudgeCaseSaveRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "已有用例的 id；新用例不传")
    private Long id;

    @Schema(description = "输入原文，一行一个参数；已有用例不改输入时不传")
    private String input;

    @Schema(description = "预期输出原文；已有用例不改时不传")
    private String expectedOutput;

    @Schema(description = "输入来源：manual / upload")
    private String inputSource;

    @Schema(description = "预期输出来源：manual / upload / standard")
    private String outputSource;

    @Schema(description = "是否和标程核对一致")
    private Boolean verified;
}
