package com.hjl.oj.model.dto.friend;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 对某个人做好友相关的操作：申请、删除、拉黑、解除拉黑
 */
@Data
@Schema(description = "对某个人的好友操作")
public class FriendTargetRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "对方的用户 id")
    private Long userId;
}
