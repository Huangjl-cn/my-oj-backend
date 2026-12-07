package com.hjl.oj.model.dto.report;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 处理一条举报：驳回，或者删消息 / 清空资料，再加一种处罚（可以只处罚）
 */
@Data
@Schema(description = "处理举报")
public class ChatReportHandleRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "举报 id")
    private Long id;

    @Schema(description = "驳回（为 true 时其他选项不看）")
    private Boolean reject;

    @Schema(description = "删掉被举报的消息（举报消息时）")
    private Boolean deleteMessage;

    @Schema(description = "清空他的昵称、头像、简介（举报资料时）")
    private Boolean clearProfile;

    @Schema(description = "处罚：none 不处罚 / mute 禁止私信几天 / ban 封号")
    private String penalty;

    @Schema(description = "把举报这个人、还没处理的其他举报一起结掉")
    private Boolean includeOthers;
}
