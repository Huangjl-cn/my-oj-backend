package com.hjl.oj.model.dto.chat;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 撤回自己发的消息（发出后 2 分钟内）
 */
@Data
@Schema(description = "撤回消息")
public class ChatRecallRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "消息 id")
    private Long messageId;
}
