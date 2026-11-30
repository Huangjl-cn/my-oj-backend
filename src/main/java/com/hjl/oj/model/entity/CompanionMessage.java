package com.hjl.oj.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * AI 陪练消息：给前端展示的对话历史
 */
@TableName(value = "companion_message")
@Data
public class CompanionMessage implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long userId;

    private Long questionId;

    private Long conversationId;

    /**
     * 见 CompanionRoleEnum
     */
    private String role;

    /**
     * 见 CompanionMessageTypeEnum
     */
    private String type;

    /**
     * 提示、解法按哪一档给的，0-3（见 HintLadder）
     */
    private Integer hintLevel;

    private String hintTrack;

    /**
     * 见 CompanionMoodEnum
     */
    private String mood;

    private Integer moodIntensity;

    private Long submissionId;

    private String content;

    /**
     * 鸭鸭这条回答的思考过程，没开思考时为空
     */
    private String thinking;

    /**
     * 用户提问时引用的代码（CodeQuote 的 JSON）
     */
    private String quote;

    /**
     * 代码修改建议（CodeEditProposal 的 JSON）
     */
    private String codeEdits;

    /**
     * 笔记的新建、修改提议（NoteProposal 列表的 JSON）
     */
    private String noteEdits;

    private Date createTime;
}
