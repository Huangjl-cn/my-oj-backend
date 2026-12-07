package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 分享给一个人的结果：一个人发不了不影响其他人
 */
@Data
@Schema(description = "分享给一个人的结果")
public class ShareResultVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long userId;

    private Boolean success;

    @Schema(description = "发不了的原因")
    private String error;

    @Schema(description = "发出的卡片消息")
    private ChatMessageVO message;
}
