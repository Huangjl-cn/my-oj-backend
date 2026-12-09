package com.hjl.oj.model.dto.feedback;

import com.hjl.oj.common.PageRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.io.Serializable;

/**
 * 管理员看题目反馈：按状态分页；待处理的先来的在前，其余新处理的在前
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "题目反馈列表")
public class QuestionFeedbackQueryRequest extends PageRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "0 待处理（默认）/ 1 已修复 / 2 不用改")
    private Integer status;

    @Schema(description = "只看这道题的")
    private Long questionId;
}
