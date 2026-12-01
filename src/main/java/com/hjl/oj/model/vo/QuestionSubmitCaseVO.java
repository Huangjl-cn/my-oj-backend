package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 一次没通过的提交出错的那个用例（全文）
 */
@Data
public class QuestionSubmitCaseVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "判题时是第几个用例（从 1 开始）")
    private Integer caseIndex;

    @Schema(description = "现在是第几个用例")
    private Integer currentIndex;

    @Schema(description = "提交之后这个用例的内容改过（下载的是现在的版本）")
    private Boolean changed;

    @Schema(description = "输入原文，一行一个参数")
    private String input;

    @Schema(description = "预期输出原文")
    private String expectedOutput;
}
