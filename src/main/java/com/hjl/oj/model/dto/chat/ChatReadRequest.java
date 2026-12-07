package com.hjl.oj.model.dto.chat;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 读到了某条消息
 */
@Data
@Schema(description = "标记已读")
public class ChatReadRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "会话 id")
    private Long conversationId;

    @Schema(description = "读到的最后一条消息 id")
    private Long messageId;
}
