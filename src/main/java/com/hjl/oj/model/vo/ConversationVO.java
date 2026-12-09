package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 会话列表里的一行，也是聊天窗口顶部要的信息（按看的人算）
 */
@Data
@Schema(description = "会话")
public class ConversationVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "会话 id")
    private Long id;

    @Schema(description = "对方；账号删了时为空")
    private ChatUserVO peer;

    @Schema(description = "我给对方的备注（是好友时）")
    private String remark;

    @Schema(description = "friend 好友 / open 不是好友但都发过消息 / waiting 我发了一条等对方回 / request 对方先发的，在陌生人消息里 / new 都没发过 / blocked 我拉黑了对方 / gone 对方已注销")
    private String state;

    @Schema(description = "置顶")
    private Boolean pinned;

    @Schema(description = "免打扰")
    private Boolean muted;

    @Schema(description = "标为完成了（之后没有新消息）：不在消息列表里，在「已完成」里")
    private Boolean done;

    @Schema(description = "未读条数")
    private Integer unread;

    @Schema(description = "我读到的最后一条消息 id")
    private Long lastReadId;

    @Schema(description = "最后一条消息")
    private ChatMessageVO lastMessage;

    @Schema(description = "最后一条消息的时间；还没有消息时是会话创建时间")
    private Date lastMessageTime;

    @Schema(description = "对方发给我的、待处理的好友申请 id")
    private Long requestId;

    @Schema(description = "我已经申请加对方、对方还没处理")
    private Boolean requestSent;
}
