package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 一条举报（管理员看）。context 和被举报人的近况只在单独取一条时有
 */
@Data
@Schema(description = "举报")
public class ChatReportVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    @Schema(description = "message 消息 / user 资料")
    private String targetType;

    @Schema(description = "原因：harass / ad / improper / other")
    private String reason;

    @Schema(description = "原因的中文")
    private String reasonText;

    @Schema(description = "补充说明")
    private String detail;

    @Schema(description = "0 待处理 / 1 已处理 / 2 驳回")
    private Integer status;

    @Schema(description = "怎么处理的：delete、clear、mute、ban 逗号分隔；驳回 reject；和别的一起结掉的 together")
    private String result;

    /**
     * 举报人；账号删了为空
     */
    private ChatUserVO reporter;

    /**
     * 被举报的人；账号删了为空
     */
    private ChatUserVO target;

    @Schema(description = "被举报的人的 id")
    private Long targetUserId;

    /**
     * 举报时的消息（举报消息时）
     */
    private ChatMessageVO message;

    /**
     * 举报时的资料：昵称、头像、简介（举报资料时）
     */
    private ChatUserVO profile;

    @Schema(description = "举报这个人、还没处理的有几条")
    private Integer targetPending;

    @Schema(description = "其中是几个不同的人举报的")
    private Integer targetReporters;

    @Schema(description = "处理的管理员")
    private String handlerName;

    private Date handleTime;

    private Date createTime;

    /**
     * 被举报的消息和前后各几条（举报消息时，单独取一条才有）；撤回的没有正文
     */
    private List<ChatMessageVO> context;

    @Schema(description = "被举报的人一共被举报过几次（单独取一条才有）")
    private Integer targetTotal;

    @Schema(description = "被举报的人现在禁止私信到什么时候（单独取一条才有）")
    private Date targetMutedUntil;
}
