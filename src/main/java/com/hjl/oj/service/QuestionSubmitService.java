package com.hjl.oj.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.IService;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitAddRequest;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitArchiveQueryRequest;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitGroupQueryRequest;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitQueryRequest;
import com.hjl.oj.model.dto.share.ShareStats;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.QuestionSubmitStatusEnum;
import com.hjl.oj.model.vo.QuestionProgressVO;
import com.hjl.oj.model.vo.QuestionSubmitGroupVO;
import com.hjl.oj.model.vo.QuestionSubmitQueueStatusVO;
import com.hjl.oj.model.vo.QuestionSubmitRankVO;
import com.hjl.oj.model.vo.QuestionSubmitSummaryVO;
import com.hjl.oj.model.vo.QuestionSubmitVO;
import com.hjl.oj.model.vo.SolvedRecordVO;
import com.hjl.oj.model.vo.LearningStatsVO;
import com.hjl.oj.model.vo.SubmitCalendarVO;

import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;

public interface QuestionSubmitService extends IService<QuestionSubmit> {

    /**
     * 题目提交
     */
    long doQuestionSubmit(QuestionSubmitAddRequest questionSubmitAddRequest, User loginUser);

    /**
     * 仅当提交处于预期状态时更新，保证状态转换由一条 SQL 原子完成。
     */
    boolean updateStatusIfCurrent(long questionSubmitId,
                                  QuestionSubmitStatusEnum currentStatus,
                                  QuestionSubmitStatusEnum targetStatus,
                                  String judgeInfo);

    /**
     * 判题有了终态（RUNNING → SUCCEED / FAILED）：一条条件 SQL 写状态、判题信息和由它算出的结果列
     * （accepted / timeMs / memoryKb / verdict，见 SubmitResult），同一个事务里更新这个人这道题的状态
     * （user_question_status）。已经不是 RUNNING 了返回 false，什么都不改
     *
     * @param submission 至少有 id、userId、questionId、createTime
     */
    boolean finishSubmission(QuestionSubmit submission, QuestionSubmitStatusEnum target, String judgeInfo);

    /**
     * 判完（RUNNING → SUCCEED，同 finishSubmission）并更新题目的提交数、通过数，在一个事务里
     */
    QuestionSubmit completeSubmissionAndUpdateStats(QuestionSubmit submission, String judgeInfo);

    /**
     * 获取查询条件
     */
    QueryWrapper<QuestionSubmit> getQueryWrapper(QuestionSubmitQueryRequest questionSubmitQueryRequest);

    /**
     * 按提交 id 和用户 id 获取提交，避免当前用户访问其他用户记录。
     */
    QuestionSubmit getByIdAndUserId(long questionSubmitId, long userId);

    /**
     * 获取题目提交封装
     */
    QuestionSubmitVO getQuestionSubmitVO(QuestionSubmit questionSubmit, User loginUser);

    /**
     * 分页获取不含提交代码的摘要。
     */
    Page<QuestionSubmitSummaryVO> getQuestionSubmitSummaryVOPage(Page<QuestionSubmit> questionSubmitPage);

    /**
     * 分页获取提交归档列表（全部提交视图）：按判题结果筛选与多字段排序，提交代码对所有登录用户可见，
     * 补充题目与用户摘要及派生判题结果。
     */
    Page<QuestionSubmitVO> getQuestionSubmitArchiveVOPage(QuestionSubmitArchiveQueryRequest archiveQueryRequest,
                                                          User loginUser);

    /**
     * 分页获取按题目聚合的提交归档（按题目视图）：先筛选提交再按题目聚合，total 为题目数量。
     */
    Page<QuestionSubmitGroupVO> getQuestionSubmitGroupVOPage(QuestionSubmitGroupQueryRequest groupQueryRequest,
                                                             User loginUser);

    /**
     * 获取提交的指标排名数据：对比人群为同题同语言、通过（Accepted）且指标有效（含本人若已通过）的提交，
     * 返回人群总数与指标大于等于本次提交（含本人与持平）的数量，比例由前端计算展示。
     */
    QuestionSubmitRankVO getQuestionSubmitRank(long submissionId);

    /**
     * 当前用户的做题进度：各难度题目总数和已通过数，以及做过的每道题的状态
     */
    QuestionProgressVO getMyQuestionProgress(User loginUser);

    /**
     * 用户已经通过的题目 id
     */
    List<Long> listSolvedQuestionIds(long userId);

    /**
     * 这个人在这些题上的状态：passed 已通过 / failed 没通过 / judging 判题中；没做过的不在结果里
     */
    Map<Long, String> questionStatuses(long userId, Collection<Long> questionIds);

    /**
     * 分享战绩用的数字：一共通过几题、连续做题天数、最近 7 天的新通过题数和每天的提交次数
     */
    ShareStats getShareStats(User loginUser);

    /**
     * 个人主页上的做题记录：按难度的通过数、近一年的日历、连续天数、通过最多的标签和语言、最近通过的题。
     * 只放公开的部分，不放错误统计、几点做题、第几次才过
     */
    SolvedRecordVO getSolvedRecord(long userId);

    /**
     * 这些人各通过了几道题库里的题（已通过审核、没删的）；没通过的人是 0
     */
    Map<Long, Long> countSolvedByUsers(Collection<Long> userIds);

    /**
     * 当前用户的做题日历：最近 days 天每天的提交次数（7～366，超出范围按边界算），以及全部提交统计
     */
    SubmitCalendarVO getMySubmitCalendar(User loginUser, int days);

    /**
     * 当前用户的学习统计：各标签的做题情况、各语言的提交情况、最近通过的题、一次通过的题目数
     */
    LearningStatsVO getMyLearningStats(User loginUser);

    /**
     * 取最老的一条待判题提交（只取 id 和提交人），无则返回 null。
     * 雪花 id 单调递增，等价于提交先后顺序，判题队列据此按提交顺序派发。
     */
    QuestionSubmit getNextWaitingSubmission();

    /**
     * 还在排队的提交（只取 id 和提交人，id 升序），最多 limit 条：调度器每轮记成排队快照
     */
    List<QuestionSubmit> listWaiting(int limit);

    /**
     * 排队的总数（排队快照没取全时用）
     */
    long countWaiting();

    /**
     * 领取一条待判题的提交：WAITING → RUNNING，派发次数加一（一条条件 SQL，多个线程、实例抢同一条只有一个成功）
     */
    boolean claimWaitingSubmission(long questionSubmitId);

    /**
     * 沙箱没给出结果：RUNNING → WAITING，等沙箱恢复后再判（判题信息不动，还是 "{}"）
     */
    boolean requeueRunningSubmission(long questionSubmitId);

    /**
     * 判题卡死回收：RUNNING 且 updateTime 早于阈值的提交，派发次数还没到 maxAttempts 的重置回 WAITING，
     * 到了的判为失败（写入 failedJudgeInfo，一条条走 finishSubmission）。返回 [重新排队的条数, 判失败的条数]。
     */
    int[] recoverStaleRunningSubmissions(Date staleThreshold, int maxAttempts, String failedJudgeInfo);

    /**
     * 获取提交的排队状态：待判题时返回前方排队人数与队列总长，
     * 队列即 WAITING 记录、按 id 升序派发，因此前方人数与实际派发顺序一致。
     */
    QuestionSubmitQueueStatusVO getQuestionSubmitQueueStatus(long submissionId);
}
