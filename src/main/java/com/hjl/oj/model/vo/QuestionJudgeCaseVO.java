package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 编辑页的一个用例。小用例直接带全文；大用例只带开头一段，要看全文再单独取。
 */
@Data
public class QuestionJudgeCaseVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    @Schema(description = "输入全文；大用例为 null，看 inputPreview")
    private String input;

    @Schema(description = "大用例输入的开头一段")
    private String inputPreview;

    @Schema(description = "输入的字节数")
    private Long inputBytes;

    @Schema(description = "预期输出全文；大用例为 null，看 outputPreview")
    private String expectedOutput;

    @Schema(description = "大用例预期输出的开头一段")
    private String outputPreview;

    @Schema(description = "预期输出的字节数")
    private Long outputBytes;

    private String inputSource;

    private String outputSource;

    private Boolean verified;
}
