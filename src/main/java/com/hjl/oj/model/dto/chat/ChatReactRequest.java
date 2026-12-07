package com.hjl.oj.model.dto.chat;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 回应一条消息：每人只留一个，换一个就替换；emoji 为空是取消
 */
@Data
@Schema(description = "表情回应")
public class ChatReactRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "消息 id")
    private Long messageId;

    @Schema(description = "表情；为空是取消我的回应")
    private String emoji;
}
