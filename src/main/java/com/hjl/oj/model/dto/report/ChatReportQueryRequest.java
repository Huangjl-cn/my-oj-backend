package com.hjl.oj.model.dto.report;

import com.hjl.oj.common.PageRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.io.Serializable;

/**
 * 管理员看举报：按状态分页；待处理的先举报的在前，其余新处理的在前
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "举报列表")
public class ChatReportQueryRequest extends PageRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "0 待处理（默认）/ 1 已处理 / 2 驳回")
    private Integer status;

    @Schema(description = "只看举报这个人的")
    private Long targetUserId;
}
