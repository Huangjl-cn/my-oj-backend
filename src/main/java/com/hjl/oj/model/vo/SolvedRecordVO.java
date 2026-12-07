package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 主页上的做题记录：只放公开的部分（通过了什么），不放错误统计、几点做题、第几次才过
 */
@Data
@Schema(description = "主页上的做题记录")
public class SolvedRecordVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 题库里各难度的题数
     */
    private DifficultyCountVO total;

    /**
     * 各难度通过的题数
     */
    private DifficultyCountVO solved;

    /**
     * 近一年每天的提交次数（没提交的日子不在其中）
     */
    private SubmitCalendarVO calendar;

    @Schema(description = "近一年有提交的天数")
    private Integer activeDays;

    @Schema(description = "连续做题天数（今天没做但昨天做了也算还在连续）")
    private Integer streak;

    /**
     * 通过最多的几个标签（不含难度），solved 是通过数
     */
    private List<TagProgressVO> tags;

    /**
     * 通过题数最多的几种语言（只有 solvedCount）
     */
    private List<LanguageStatVO> languages;

    /**
     * 最近第一次通过的题（没有 attempts）
     */
    private List<SolvedQuestionVO> recentSolved;
}
