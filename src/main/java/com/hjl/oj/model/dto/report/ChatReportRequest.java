package com.hjl.oj.model.dto.report;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 举报一条消息（messageId），或者一个人的资料（userId），二选一
 */
@Data
@Schema(description = "举报")
public class ChatReportRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "举报这条消息（只能举报别人发给我的）")
    private Long messageId;

    @Schema(description = "举报这个人的资料：昵称、头像、简介")
    private Long userId;

    @Schema(description = "原因：harass 骚扰 / ad 广告 / improper 不当内容 / other 其他")
    private String reason;

    @Schema(description = "补充说明，最多 200 字")
    @ToString.Exclude
    private String detail;

    @Schema(description = "同时拉黑对方")
    private Boolean block;
}
