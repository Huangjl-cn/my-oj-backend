package com.hjl.oj.model.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 判题用例：一行一个用例，输入和预期输出都存原文
 */
@TableName(value = "question_judge_case")
@Data
public class QuestionJudgeCase implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long questionId;

    /**
     * 在题目里的顺序，从 0 开始
     */
    private Integer sortOrder;

    /**
     * 程序从标准输入读到的内容：一行一个参数，每个值是 JSON，不含最后的换行
     */
    private String input;

    /**
     * 判题时的标准输入（input 加末尾换行）的 SHA-256：MySQL 的生成列，代码只读不写（V25）
     */
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private String stdinHash;

    /**
     * 预期输出（一个 JSON 值）
     */
    private String expectedOutput;

    /**
     * 输入从哪来：manual 手填 / upload 上传
     */
    private String inputSource;

    /**
     * 预期输出从哪来：manual 手填 / upload 上传 / standard 标程生成
     */
    private String outputSource;

    /**
     * 是否和标程的结果核对过且一致（1 是），改了用例或标程就作废
     */
    private Integer verified;

    private Date createTime;

    private Date updateTime;
}
