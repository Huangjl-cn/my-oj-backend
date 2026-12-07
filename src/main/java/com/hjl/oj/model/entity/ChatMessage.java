package com.hjl.oj.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 聊天消息；id 是雪花 id，按 id 排就是发送顺序
 */
@TableName(value = "chat_message")
@Data
public class ChatMessage implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long conversationId;

    /**
     * 谁发的；系统消息记在触发它的人名下
     */
    private Long senderId;

    /**
     * text 文字 / system 系统提示 / card 卡片 / sticker OJ 表情（ChatMessageTypeEnum）
     */
    private String type;

    /**
     * 正文，撤回后清空
     */
    @ToString.Exclude
    private String content;

    /**
     * 页面生成的 id：发送重试时不重复保存
     */
    private String clientId;

    private Integer recalled;

    /**
     * 管理员因举报删掉的（同时 recalled = 1）
     */
    private Integer removed;

    /**
     * 卡片类型（ChatCardTypeEnum）；不是卡片为空
     */
    private String cardType;

    /**
     * 卡片指向的对象 id（战绩为空）
     */
    private Long cardId;

    /**
     * 分享时的快照（JSON）：标题等，对象没了时还能显示；战绩的数字
     */
    private String cardData;

    private Date createTime;
}
