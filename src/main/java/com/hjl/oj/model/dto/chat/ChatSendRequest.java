package com.hjl.oj.model.dto.chat;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 发一条文字消息。content 不进日志
 */
@Data
@Schema(description = "发消息")
public class ChatSendRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "会话 id")
    private Long conversationId;

    @Schema(description = "正文，最多 2000 字")
    @ToString.Exclude
    private String content;

    @Schema(description = "页面生成的 id（最长 64）：发送重试时不重复保存")
    private String clientId;
}
