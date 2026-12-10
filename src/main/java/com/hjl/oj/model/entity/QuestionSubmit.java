package com.hjl.oj.model.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 题目提交
 */
@TableName(value = "question_submit")
@Data
public class QuestionSubmit implements Serializable {
    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;
    /**
     * id
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 题目 id
     */
    private Long questionId;
    /**
     * 创建用户 id
     */
    private Long userId;
    /**
     * 编程语言
     */
    private String language;
    /**
     * 用户提交代码
     */
    private String code;
    /**
     * 判题信息（json 对象）
     */
    private String judgeInfo;
    /**
     * 判题状态（0-待判题，1-判题中，2-成功，3-失败）
     */
    private Integer status;

    /**
     * 是否通过：1 / 0，还没判完是 null（判完时和状态一起写，见 SubmitResult）
     */
    private Integer accepted;

    /**
     * 用时（毫秒）；判题失败的没有
     */
    private Integer timeMs;

    /**
     * 内存峰值（KB）；判题失败的没有
     */
    private Integer memoryKb;

    /**
     * 结果分类（Verdict 的名字）
     */
    private String verdict;
    /**
     * 派发判题的次数（领取时加一；沙箱出错退回排队、卡死回收后会再派）
     */
    private Integer judgeAttempts;
    /**
     * 创建时间
     */
    private Date createTime;
    /**
     * 更新时间
     */
    private Date updateTime;
    /**
     * 是否删除
     */
    @TableLogic
    private Integer isDelete;
}