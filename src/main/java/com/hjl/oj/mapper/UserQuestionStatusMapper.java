package com.hjl.oj.mapper;

import org.apache.ibatis.annotations.Param;

import java.util.Date;

/**
 * 每人每题的状态（user_question_status，实体 UserQuestionStatus）。主键是 userId + questionId 两列，
 * MyBatis-Plus 的通用方法按单列主键工作，所以不继承 BaseMapper，只写用到的 SQL
 */
public interface UserQuestionStatusMapper {

    /**
     * 一个提交判完了：没有这行就建，有就更新。通过的话记下第一次通过（id 更小的才算更早：
     * 同一个人两个提交可能后交的先判完），通过过的不会变回没通过。一条 upsert，并发也不会丢
     *
     * @param attemptsToAccept 通过时这次是这道题的第几次提交；没通过时为 null
     */
    int recordJudged(@Param("userId") long userId,
                     @Param("questionId") long questionId,
                     @Param("submissionId") long submissionId,
                     @Param("submitTime") Date submitTime,
                     @Param("accepted") boolean accepted,
                     @Param("attemptsToAccept") Integer attemptsToAccept);
}
