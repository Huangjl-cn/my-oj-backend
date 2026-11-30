package com.hjl.oj.model.dto.companion;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 记下用户对一条代码修改建议的决定（代码由前端写进编辑器，这里只记状态）
 */
@Data
public class CompanionCodeEditDecideRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "建议所在的消息 id")
    private Long messageId;

    @Schema(description = "accepted 接受 / rejected 拒绝")
    private String decision;
}
