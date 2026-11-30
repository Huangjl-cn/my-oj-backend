package com.hjl.oj.model.dto.question;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 管理员审核一道题：通过，或者写上理由驳回（已通过的也可以驳回，相当于从题库下架）
 */
@Data
public class QuestionReviewRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "题目 id")
    private Long id;

    @Schema(description = "true 通过 / false 驳回")
    private Boolean approved;

    @Schema(description = "驳回的理由，驳回时必填，最多 200 字")
    private String message;
}
