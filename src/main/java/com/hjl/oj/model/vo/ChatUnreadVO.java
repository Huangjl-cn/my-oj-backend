package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 侧栏红点：数字和小圆点
 */
@Data
@Schema(description = "未读汇总")
public class ChatUnreadVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "好友和已经聊起来的陌生人的未读条数（不含免打扰）")
    private Integer messages;

    @Schema(description = "免打扰的会话或陌生人消息里有未读（只亮小圆点）")
    private Boolean quiet;

    @Schema(description = "有未读的陌生人消息个数")
    private Integer strangers;

    @Schema(description = "待处理的好友申请个数")
    private Integer friendRequests;
}
