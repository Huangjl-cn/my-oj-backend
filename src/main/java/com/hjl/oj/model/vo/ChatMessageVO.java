package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 一条聊天消息；撤回的 content 为空
 */
@Data
@Schema(description = "聊天消息")
public class ChatMessageVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "消息 id，按 id 排就是发送顺序")
    private Long id;

    @Schema(description = "会话 id")
    private Long conversationId;

    @Schema(description = "谁发的")
    private Long senderId;

    @Schema(description = "text 文字 / system 系统提示")
    private String type;

    @Schema(description = "正文；撤回后为空")
    private String content;

    @Schema(description = "已撤回")
    private Boolean recalled;

    @Schema(description = "发送时页面生成的 id")
    private String clientId;

    @Schema(description = "发送时间")
    private Date createTime;
}
