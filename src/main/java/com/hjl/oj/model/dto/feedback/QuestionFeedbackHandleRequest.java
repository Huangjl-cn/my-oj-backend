package com.hjl.oj.model.dto.feedback;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 处理一条题目反馈：改好了，或者不用改；可以回一句
 */
@Data
@Schema(description = "处理题目反馈")
public class QuestionFeedbackHandleRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    @Schema(description = "1 已修复 / 2 不用改")
    private Integer status;

    @Schema(description = "回复反馈的人，最多 200 字（可选）")
    @ToString.Exclude
    private String reply;

    @Schema(description = "这道题其他待处理的反馈一起结掉（同样的状态和回复）")
    private Boolean includeSameQuestion;
}
