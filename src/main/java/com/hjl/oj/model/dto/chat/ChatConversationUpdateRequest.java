package com.hjl.oj.model.dto.chat;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 改自己这边的会话设置；为空的项不改
 */
@Data
@Schema(description = "会话设置")
public class ChatConversationUpdateRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "会话 id")
    private Long conversationId;

    @Schema(description = "置顶")
    private Boolean pinned;

    @Schema(description = "免打扰")
    private Boolean muted;

    @Schema(description = "标为完成（收进「已完成」，同时读完）/ 移回消息列表；来了新消息自动回到列表")
    private Boolean done;
}
