package com.hjl.oj.model.dto.friend;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 处理一条好友申请：通过或忽略（忽略不通知对方）
 */
@Data
@Schema(description = "处理好友申请")
public class FriendRequestHandleRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "申请 id")
    private Long requestId;

    @Schema(description = "true 通过 / false 忽略")
    private Boolean accept;
}
