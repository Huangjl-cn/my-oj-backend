package com.hjl.oj.model.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 每人每题的状态（主键 userId + questionId）：只记判完的提交。判完时和提交的状态在同一个事务里更新
 * （{@code UserQuestionStatusMapper.recordJudged}），已有的由 V22 回填
 */
@TableName(value = "user_question_status")
@Data
public class UserQuestionStatus implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    private Long userId;

    private Long questionId;

    /**
     * 通过过没有：1 / 0
     */
    private Integer accepted;

    /**
     * 第一次通过的提交
     */
    private Long firstAcceptedId;

    /**
     * 第一次通过的提交是什么时候交的
     */
    private Date firstAcceptedTime;

    /**
     * 第一次通过是这道题的第几次提交（按提交先后，含那次）
     */
    private Integer attemptsToAccept;

    private Date createTime;

    private Date updateTime;
}
