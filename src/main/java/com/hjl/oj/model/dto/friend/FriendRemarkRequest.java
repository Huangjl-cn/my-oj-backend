package com.hjl.oj.model.dto.friend;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 改好友的备注；空 = 去掉备注
 */
@Data
@Schema(description = "改好友备注")
public class FriendRemarkRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "好友的用户 id")
    private Long userId;

    @Schema(description = "备注，最多 20 个字；空就去掉")
    private String remark;
}
