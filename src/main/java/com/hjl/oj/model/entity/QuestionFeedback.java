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
 * 题目反馈：做题的人说这道题哪里有问题
 */
@TableName(value = "question_feedback")
@Data
public class QuestionFeedback implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long questionId;

    private Long userId;

    /**
     * QuestionFeedbackTypeEnum
     */
    private String type;

    @ToString.Exclude
    private String content;

    /**
     * 截图地址（JSON 数组）
     */
    private String images;

    /**
     * 反馈时编辑器里的语言
     */
    private String language;

    /**
     * 0 待处理 / 1 已修复 / 2 不用改（QuestionFeedbackStatusEnum）
     */
    private Integer status;

    @ToString.Exclude
    private String reply;

    private Long handlerId;

    private Date handleTime;

    private Date createTime;
}
