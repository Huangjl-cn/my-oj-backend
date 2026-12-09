package com.hjl.oj.model.dto.feedback;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 反馈一道题的问题
 */
@Data
@Schema(description = "题目反馈")
public class QuestionFeedbackAddRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long questionId;

    @Schema(description = "statement 题面 / case 用例 / starter 初始代码 / solution 题解 / other 其他")
    private String type;

    @Schema(description = "哪里有问题，最多 500 字")
    @ToString.Exclude
    private String content;

    @Schema(description = "截图地址，最多 3 张，要是自己传的反馈截图（purpose=feedback）")
    private List<String> images;

    @Schema(description = "编辑器里正在用的语言（可选）")
    private String language;
}
