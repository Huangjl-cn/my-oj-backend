package com.hjl.oj.model.dto.question;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 用标程跑一遍用例：生成预期输出，或者和已有的预期输出核对
 */
@Data
public class StandardRunRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "已有题目的 id；新建题目不传（用例要全部带内容）")
    private Long questionId;

    @Schema(description = "generate 生成预期输出 / verify 和已有的预期输出核对")
    private String mode;

    @Schema(description = "标程的语言")
    private String language;

    @Schema(description = "标程代码")
    @ToString.Exclude
    private String code;

    @Schema(description = "页面上当前的输入参数定义和输出类型（可以还没保存）")
    private JudgeCaseConfig judgeCase;

    @Schema(description = "页面上当前的判题配置，用它的时间限制；不传用沙箱默认")
    private JudgeConfig judgeConfig;

    @Schema(description = "要跑的用例，按顺序")
    @ToString.Exclude
    private List<StandardRunCase> cases;

    /**
     * 要跑的一个用例。已保存且没改的部分只传 id，从数据库取
     */
    @Data
    public static class StandardRunCase implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        @Schema(description = "页面上的用例标识，结果按它对应回去")
        private String key;

        @Schema(description = "已保存用例的 id")
        private Long id;

        @Schema(description = "输入原文；不传就用已保存的")
        @ToString.Exclude
        private String input;

        @Schema(description = "预期输出原文（核对时用）；不传就用已保存的")
        @ToString.Exclude
        private String expectedOutput;
    }
}
