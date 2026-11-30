package com.hjl.oj.model.dto.question;

import com.hjl.oj.common.PageRequest;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 查询请求
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class QuestionQueryRequest extends PageRequest implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;
    /**
     * id
     */
    private Long id;
    /**
     * 创建用户 id
     */
    private Long userId;
    /**
     * 标题
     */
    private String title;
    /**
     * 内容
     */
    private String content;
    /**
     * 标签列表（json 数组）
     */
    private List<String> tags;

    /**
     * 难度：easy / medium / hard（也认 简单 / 中等 / 困难），匹配标签里两种写法中的任意一种
     */
    private String difficulty;

    /**
     * 只看当前用户还没通过的题（需要登录）
     */
    private Boolean unsolvedOnly;

    /**
     * 审核状态：0 待审核 / 1 已通过 / 2 未通过。题库列表固定只看已通过的，管理员列表和「我的题目」可以按它筛
     */
    private Integer reviewStatus;
    /**
     * 题目答案
     */
    private String answer;
}