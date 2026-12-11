package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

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

    @Schema(description = "text 文字 / system 系统提示 / card 卡片 / sticker OJ 表情（content 是表情的标识）/ image 图片（看 image）")
    private String type;

    @Schema(description = "正文；卡片消息是附言（可以为空）；图片消息为空；撤回后为空")
    private String content;

    @Schema(description = "卡片类型（卡片消息才有）：question / solution / submission / note / list / stats")
    private String cardType;

    @Schema(description = "卡片指向的对象 id")
    private Long cardId;

    @Schema(description = "卡片内容；撤回后为空")
    private ChatCardVO card;

    @Schema(description = "图片（图片消息才有）；撤回后为空")
    private ChatImageVO image;

    @Schema(description = "已撤回")
    private Boolean recalled;

    @Schema(description = "管理员因举报删掉的（同时 recalled 为 true）")
    private Boolean removed;

    @Schema(description = "表情回应，先回应的在前；撤回的消息没有")
    private List<ChatReactionVO> reactions;

    @Schema(description = "发送时页面生成的 id")
    private String clientId;

    @Schema(description = "发送时间")
    private Date createTime;
}
