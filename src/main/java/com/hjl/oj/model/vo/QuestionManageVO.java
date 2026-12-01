package com.hjl.oj.model.vo;

import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeConfig;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 题目创建者或管理员编辑题目时使用的完整数据。
 */
@Data
public class QuestionManageVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long userId;

    private String title;

    private String content;

    private List<String> tags;

    private String answer;

    private Integer submitNum;

    private Integer acceptedNum;

    @Schema(description = "审核状态：0 待审核 / 1 已通过 / 2 未通过")
    private Integer reviewStatus;

    @Schema(description = "没通过的理由")
    private String reviewMessage;

    private JudgeConfig judgeConfig;

    private JudgeCaseConfig judgeCase;

    @Schema(description = "判题用例，按顺序")
    private List<QuestionJudgeCaseVO> judgeCases;

    @Schema(description = "标程的语言")
    private String standardLanguage;

    @Schema(description = "标程代码")
    private String standardCode;

    private Date createTime;

    private Date updateTime;
}
