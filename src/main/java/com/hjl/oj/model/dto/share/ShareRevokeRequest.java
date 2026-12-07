package com.hjl.oj.model.dto.share;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 收回分享：对方不能再看这篇笔记 / 这个题单
 */
@Data
@Schema(description = "收回分享")
public class ShareRevokeRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "note / list")
    private String type;

    @Schema(description = "笔记或题单 id")
    private Long id;

    @Schema(description = "收回谁的")
    private Long userId;
}
