package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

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

    @Schema(description = "没读的通知条数")
    private Integer notifications;

    @Schema(description = "我被禁止私信到什么时候；没禁为空")
    private Date mutedUntil;

    @Schema(description = "我被多人举报、还没处理完：暂时不能给陌生人发消息和加好友")
    private Boolean paused;
}
