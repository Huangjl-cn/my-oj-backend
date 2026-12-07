package com.hjl.oj.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.hjl.oj.model.dto.questionsubmit.FirstAcceptedRow;
import com.hjl.oj.model.dto.questionsubmit.HourCountRow;
import com.hjl.oj.model.dto.questionsubmit.LanguageStatRow;
import com.hjl.oj.model.dto.questionsubmit.QuestionProgressRow;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitGroupRow;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitRankStatsRow;
import com.hjl.oj.model.dto.questionsubmit.SubmitDayRow;
import com.hjl.oj.model.dto.questionsubmit.UserSolvedCountRow;
import com.hjl.oj.model.dto.questionsubmit.VerdictCountRow;
import com.hjl.oj.model.entity.QuestionSubmit;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * @author hjl15
 * @description 针对表【question_submit(题目提交)】的数据库操作Mapper
 * @createDate 2025-12-18 18:55:53
 */
public interface QuestionSubmitMapper extends BaseMapper<QuestionSubmit> {

    /**
     * 分页获取按题目聚合的提交归档行（rn=1 即每题筛选范围内最近一次提交）
     * <p>judgeResultSql / orderSql 由服务端根据枚举白名单生成，禁止拼接客户端输入；
     * language / userId / userIds 为客户端输入，经 #{} 预编译绑定。
     *
     * @param page           分页参数（需关闭自动 count）
     * @param judgeResultSql 判题结果筛选片段（前导 AND，可为空串）
     * @param language       编程语言筛选（空不过滤）
     * @param userId         提交用户 id 筛选（空不过滤）
     * @param userIds        提交者昵称解析出的用户 id 集合（空集合不过滤，匹配不到用户时由服务层短路返回空页）
     * @param orderSql       排序片段（ORDER BY 开头）
     */
    IPage<QuestionSubmitGroupRow> selectQuestionGroupPage(IPage<QuestionSubmitGroupRow> page,
                                                          @Param("judgeResultSql") String judgeResultSql,
                                                          @Param("language") String language,
                                                          @Param("userId") Long userId,
                                                          @Param("userIds") List<Long> userIds,
                                                          @Param("orderSql") String orderSql);

    /**
     * 统计有符合条件提交的题目数量（与 selectQuestionGroupPage 的筛选和联表保持一致）
     *
     * @param judgeResultSql 判题结果筛选片段（前导 AND，可为空串）
     * @param language       编程语言筛选（空不过滤）
     * @param userId         提交用户 id 筛选（空不过滤）
     * @param userIds        提交者昵称解析出的用户 id 集合（空集合不过滤）
     */
    Long countQuestionGroup(@Param("judgeResultSql") String judgeResultSql,
                            @Param("language") String language,
                            @Param("userId") Long userId,
                            @Param("userIds") List<Long> userIds);

    /**
     * 统计同题同语言、通过（Accepted）且指标有效（含本人若已通过）的提交中，
     * 耗时/内存大于等于目标提交（含本人与持平）的数量与人群总数。
     * <p>"超过"按不快于本次提交计，因此首次提交为 1/1（即超过 100%）；time / memory 允许为 null。
     *
     * @param acceptedSql Accepted 筛选片段（服务端枚举常量，来自 JudgeResultEnum）
     * @param questionId  目标提交的题目 id
     * @param language    目标提交的编程语言
     * @param time        目标提交耗时（ms），可为 null
     * @param memory      目标提交内存（KB），可为 null
     */
    QuestionSubmitRankStatsRow selectQuestionLanguageRankStats(@Param("acceptedSql") String acceptedSql,
                                                               @Param("questionId") long questionId,
                                                               @Param("language") String language,
                                                               @Param("time") Long time,
                                                               @Param("memory") Long memory);

    /**
     * 用户在每道题上的提交汇总：是否通过过、是否有还在判题的提交（只统计未删除的题）
     *
     * @param acceptedSql Accepted 筛选片段（服务端枚举常量，来自 JudgeResultEnum）
     * @param userId      用户 id
     */
    List<QuestionProgressRow> selectUserQuestionProgress(@Param("acceptedSql") String acceptedSql,
                                                         @Param("userId") long userId);

    /**
     * 用户最近 days 天（含今天）每天的提交次数和通过次数，只有有提交的日子
     */
    List<SubmitDayRow> selectUserSubmitDays(@Param("acceptedSql") String acceptedSql,
                                            @Param("userId") long userId,
                                            @Param("days") int days);

    /**
     * 用户全部的提交次数和通过次数（day 为空）
     */
    SubmitDayRow selectUserSubmitTotals(@Param("acceptedSql") String acceptedSql,
                                        @Param("userId") long userId);

    /**
     * 用户按语言的提交次数、通过次数、通过的题目数，按提交次数从多到少
     */
    List<LanguageStatRow> selectUserLanguageStats(@Param("acceptedSql") String acceptedSql,
                                                  @Param("userId") long userId);

    /**
     * 用户在每道题（只算未删除的题）上第一次通过的那次提交：通过时间、语言、是第几次提交；按通过时间从近到远
     */
    List<FirstAcceptedRow> selectUserFirstAccepted(@Param("acceptedSql") String acceptedSql,
                                                   @Param("userId") long userId);

    /**
     * 用户最近 days 天（含今天）在一天里各个小时的提交次数，只有有提交的小时
     */
    List<HourCountRow> selectUserHourCounts(@Param("userId") long userId, @Param("days") int days);

    /**
     * 用户判完的提交（成功判完和判题失败）按「状态 + 判题消息第一行」分组的次数
     */
    List<VerdictCountRow> selectUserVerdictCounts(@Param("userId") long userId);

    /**
     * 这些人各通过了几道题库里的题（已通过审核、没删的）；一道都没通过的人不返回
     */
    List<UserSolvedCountRow> selectSolvedCounts(@Param("acceptedSql") String acceptedSql,
                                                @Param("userIds") Collection<Long> userIds);
}
