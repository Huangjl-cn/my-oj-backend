package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 聊天里的一张卡片：分享时存下的快照，加上按看的人现算的信息。不同类型用到的字段不同，没用到的为空
 */
@Data
@Schema(description = "聊天卡片")
public class ChatCardVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "question 题目 / solution 题解 / submission 提交 / note 笔记 / list 题单 / stats 战绩")
    private String type;

    @Schema(description = "指向的对象：题目、提交、笔记、题单的 id；题解是题目 id；战绩为空")
    private Long id;

    @Schema(description = "还能不能打开；false 时显示「已失效」（删了、收回了、不再是好友）")
    private Boolean available;

    @Schema(description = "标题：题目名、笔记标题、题单名；失效时是分享时的标题")
    private String title;

    // region 题目、题解

    @Schema(description = "题目的标签（含难度标签）")
    private List<String> tags;

    private Integer submitNum;

    private Integer acceptedNum;

    @Schema(description = "看卡片的人在这道题上的状态：passed / failed / judging；没做过为空")
    private String viewerStatus;

    @Schema(description = "发卡片的人在这道题上的状态，取值同上")
    private String senderStatus;

    // endregion

    // region 提交、笔记

    @Schema(description = "所属题目（提交、笔记）")
    private Long questionId;

    private String questionTitle;

    @Schema(description = "判题结果（分享时的）：accepted / wrong_answer / time_limit / memory_limit / runtime_error / "
            + "compile_error / other")
    private String judgeResult;

    @Schema(description = "判题结果的说法，例如「通过」「答案错误」")
    private String judgeText;

    private String language;

    @Schema(description = "耗时（ms）")
    private Long time;

    @Schema(description = "内存（KB）")
    private Long memory;

    @Schema(description = "耗时超过了同题同语言通过提交的百分之多少（0～100），只有通过的提交才有")
    private Double beatPercent;

    @Schema(description = "作者：提交的人，笔记、题单、战绩的主人")
    private Long authorId;

    private String authorName;

    @Schema(description = "笔记开头的纯文字摘要（能打开时才有）")
    private String excerpt;

    @Schema(description = "笔记最后修改时间")
    private Date updateTime;

    // endregion

    // region 题单

    @Schema(description = "题单类型：favorite / custom / official")
    private String listType;

    private Integer questionCount;

    @Schema(description = "其中看卡片的人通过了几道")
    private Integer solvedCount;

    // endregion

    // region 战绩（分享那一刻的数字）

    @Schema(description = "一共通过了几道题")
    private Integer solved;

    @Schema(description = "连续做题天数")
    private Integer streak;

    @Schema(description = "最近 7 天第一次通过的题数")
    private Integer weekSolved;

    @Schema(description = "最近 7 天的提交次数")
    private Integer weekSubmits;

    @Schema(description = "最近 7 天每天的提交次数，从 6 天前到今天")
    private List<Integer> weekDays;

    /**
     * 按难度的通过数（2026-12 之后分享的才有）。不用 @Schema 写说明：写在引用别的类型的字段上，
     * springdoc 会把它当成 DifficultyCountVO 本身的说明
     */
    private DifficultyCountVO solvedByDifficulty;

    @Schema(description = "分享的那天 yyyy-MM-dd（2026-12 之后分享的才有）")
    private String statsDate;

    @Schema(description = "最近 84 天（12 周）每天的提交次数，从 83 天前到分享那天（2026-12 之后分享的才有）")
    private List<Integer> calendarDays;

    // endregion
}
