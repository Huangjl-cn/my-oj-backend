package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 一条题目反馈。反馈的人自己看时没有 user、handlerName、questionPending
 */
@Data
@Schema(description = "题目反馈")
public class QuestionFeedbackVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long questionId;

    @Schema(description = "题目名；题目删了为空")
    private String questionTitle;

    @Schema(description = "statement 题面 / case 用例 / starter 初始代码 / solution 题解 / other 其他")
    private String type;

    @Schema(description = "类型的中文")
    private String typeText;

    private String content;

    @Schema(description = "截图地址")
    private List<String> images;

    @Schema(description = "反馈时编辑器里的语言")
    private String language;

    @Schema(description = "0 待处理 / 1 已修复 / 2 不用改")
    private Integer status;

    @Schema(description = "管理员的回复")
    private String reply;

    /**
     * 反馈的人；账号删了为空（管理员看时才有）
     */
    private ChatUserVO user;

    @Schema(description = "处理的管理员（管理员看时才有）")
    private String handlerName;

    @Schema(description = "这道题一共有几条待处理的反馈（管理员看时才有）")
    private Integer questionPending;

    private Date handleTime;

    private Date createTime;
}
