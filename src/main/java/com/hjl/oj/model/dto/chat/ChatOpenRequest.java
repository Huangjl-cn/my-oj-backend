package com.hjl.oj.model.dto.chat;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 打开和某个人的会话（没有就建一个；对方在发消息前看不到）
 */
@Data
@Schema(description = "打开会话")
public class ChatOpenRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "对方的用户 id")
    private Long userId;
}
