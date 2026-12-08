package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 一个好友的在线状态。只给好友看，而且两个人都要开着「显示在线状态」；只说到哪天，不给具体时间
 */
@Data
@Schema(description = "好友的在线状态")
public class FriendPresenceVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "好友的用户 id")
    private Long userId;

    @Schema(description = "在线（开着网站）；推送里为空表示看不到了（对方关了在线状态）")
    private Boolean online;

    @Schema(description = "不在线时最近哪天来过：0 今天、1 昨天、N 是 N 天前；超过 30 天或不知道为空")
    private Integer lastSeenDays;
}
