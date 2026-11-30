package com.hjl.oj.model.dto.companion;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 拒绝鸭鸭的一条笔记提议
 */
@Data
public class CompanionNoteRejectRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "提议所在的消息 id")
    private Long messageId;

    @Schema(description = "第几条提议（消息的 noteEdits 下标，从 0 开始）")
    private Integer index;
}
