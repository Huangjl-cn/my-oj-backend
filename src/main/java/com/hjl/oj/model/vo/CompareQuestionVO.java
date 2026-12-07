package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 「和我比」里的一道题
 */
@Data
@Schema(description = "和我比的一道题")
public class CompareQuestionVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long questionId;

    private String title;

    @Schema(description = "标签（含难度）")
    private List<String> tags;

    private Integer submitNum;

    private Integer acceptedNum;

    @Schema(description = "我的状态：passed 已通过 / failed 做过没通过 / judging 判题中 / 空 没做过")
    private String myStatus;
}
