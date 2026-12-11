package com.hjl.oj.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.hjl.oj.account.AttemptCounter;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.companion.context.Verdict;
import com.hjl.oj.constant.CommonConstant;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.judge.SubmitResult;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.judge.queue.JudgeQueueStatus;
import com.hjl.oj.judge.queue.SubmissionQueuedEvent;
import com.hjl.oj.mapper.QuestionSubmitMapper;
import com.hjl.oj.mapper.UserQuestionStatusMapper;
import com.hjl.oj.model.dto.questionsubmit.*;
import com.hjl.oj.model.dto.share.ShareStats;
import com.hjl.oj.model.dto.questionsubmit.LanguageStatRow;
import com.hjl.oj.model.dto.questionsubmit.QuestionProgressRow;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.JudgeResultEnum;
import com.hjl.oj.model.enums.QuestionReviewStatusEnum;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import com.hjl.oj.model.enums.QuestionSubmitStatusEnum;
import com.hjl.oj.model.vo.DifficultyCountVO;
import com.hjl.oj.model.vo.LanguageStatVO;
import com.hjl.oj.model.vo.LearningStatsVO;
import com.hjl.oj.model.vo.QuestionProgressVO;
import com.hjl.oj.model.vo.QuestionSubmitGroupVO;
import com.hjl.oj.model.vo.QuestionSubmitQueueStatusVO;
import com.hjl.oj.model.vo.QuestionSubmitRankVO;
import com.hjl.oj.model.vo.QuestionSubmitSummaryVO;
import com.hjl.oj.model.vo.QuestionSubmitVO;
import com.hjl.oj.model.vo.SolvedQuestionVO;
import com.hjl.oj.model.vo.SolvedRecordVO;
import com.hjl.oj.model.vo.SubmitCalendarVO;
import com.hjl.oj.model.vo.SubmitDayVO;
import com.hjl.oj.model.vo.TagProgressVO;
import com.hjl.oj.model.vo.VerdictCountVO;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.QuestionSubmitService;
import com.hjl.oj.service.UserService;
import com.hjl.oj.utils.QuestionStats;
import com.hjl.oj.utils.SqlUtils;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Slf4j
public class QuestionSubmitServiceImpl extends ServiceImpl<QuestionSubmitMapper, QuestionSubmit>
        implements QuestionSubmitService {

    /**
     * 还没通过审核的题（服务端常量，不含客户端输入）
     */
    static final String NOT_APPROVED_QUESTION_IDS =
            "select id from question where reviewStatus <> " + QuestionReviewStatusEnum.APPROVED.getValue();

    /**
     * 归档排序字段：提交时间
     */
    private static final String SORT_FIELD_CREATE_TIME = "createTime";
    /**
     * 全部提交每页最多几条：每条带代码，页太大一次就要读出几 MB
     */
    private static final int MAX_ARCHIVE_PAGE_SIZE = 50;
    /**
     * 做题日历最少、最多统计多少天
     */
    private static final int MIN_CALENDAR_DAYS = 7;
    private static final int MAX_CALENDAR_DAYS = 366;

    /**
     * 战绩里「最近几天」
     */
    private static final int SHARE_WEEK_DAYS = 7;

    /**
     * 战绩卡片上的做题日历：最近几天（12 周）
     */
    private static final int SHARE_CALENDAR_DAYS = 84;
    /**
     * 学习统计里「最近通过」最多列几道
     */
    private static final int RECENT_SOLVED_LIMIT = 10;

    private static final int FIRST_TRY_RECENT_LIMIT = 6;

    /**
     * 「最常卡住的标签」只算通过了至少这么多道题的标签（都不够时放宽）
     */
    private static final int STUCK_TAG_MIN_SOLVED = 2;

    private static final int STUCK_TAG_LIMIT = 3;

    /**
     * 「什么时候做题」看最近一年
     */
    private static final int HOUR_STATS_DAYS = 365;

    /**
     * 个人主页：日历看近一年，最近通过列几道，标签、语言列几个
     */
    private static final int HOME_CALENDAR_DAYS = 365;

    private static final int HOME_RECENT_LIMIT = 20;

    private static final int HOME_TAG_LIMIT = 5;

    private static final int HOME_LANGUAGE_LIMIT = 3;

    /**
     * 归档排序字段：判题耗时（judgeInfo.time，ms）
     */
    private static final String SORT_FIELD_JUDGE_TIME = "judgeTime";
    /**
     * 归档排序字段：判题内存（judgeInfo.memory，KB）
     */
    private static final String SORT_FIELD_JUDGE_MEMORY = "judgeMemory";
    /**
     * 聚合排序字段：最近提交时间
     */
    private static final String SORT_FIELD_LATEST_SUBMIT_TIME = "latestSubmitTime";
    /**
     * 聚合排序字段：最短判题耗时
     */
    private static final String SORT_FIELD_BEST_TIME = "bestTime";
    /**
     * 聚合排序字段：最小判题内存
     */
    private static final String SORT_FIELD_BEST_MEMORY = "bestMemory";
    /**
     * 归档列表允许的排序字段白名单（缺省按提交时间）
     */
    private static final Set<String> ARCHIVE_SORT_FIELDS =
            Set.of(SORT_FIELD_CREATE_TIME, SORT_FIELD_JUDGE_TIME, SORT_FIELD_JUDGE_MEMORY);
    /**
     * 按题目聚合允许的排序字段白名单（缺省按最近提交时间）
     */
    private static final Set<String> GROUP_SORT_FIELDS =
            Set.of(SORT_FIELD_LATEST_SUBMIT_TIME, SORT_FIELD_BEST_TIME, SORT_FIELD_BEST_MEMORY);
    @Resource
    private QuestionService questionService;
    @Resource
    private UserService userService;
    @Resource
    private ApplicationEventPublisher eventPublisher;
    @Resource
    private AttemptCounter attemptCounter;
    @Resource
    private UserQuestionStatusMapper userQuestionStatusMapper;
    @Resource
    private TransactionTemplate transactionTemplate;

    @Resource
    private JudgeQueueStatus judgeQueueStatus;
    /**
     * 每人同时最多几个提交在排队或判题：一个人连着点提交会占满队列，别人要等很久
     */
    @Value("${judge.submit.max-active:2}")
    private int maxActiveSubmissions;
    /**
     * 每人每分钟最多提交几次（单实例内存计数）
     */
    @Value("${judge.submit.per-minute:10}")
    private int submissionsPerMinute;

    /**
     * SUM 聚合在无匹配行时返回 null，对外统一为 0
     */
    private static Long zeroIfNull(Long value) {
        return value == null ? 0L : value;
    }

    /**
     * 提交题目
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public long doQuestionSubmit(QuestionSubmitAddRequest questionSubmitAddRequest, User loginUser) {
        //检验编程语言是否合法
        String language = questionSubmitAddRequest.getLanguage();
        QuestionSubmitLanguageEnum languageEnum = QuestionSubmitLanguageEnum.getEnumByValue(language);
        if (languageEnum == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "编程语言错误");
        }
        // 题要存在、对当前用户可见（待审核、没通过的只有作者和管理员能提交）
        questionService.getVisibleQuestion(questionSubmitAddRequest.getQuestionId(), loginUser);
        long userId = loginUser.getId();
        long active = this.count(new LambdaQueryWrapper<QuestionSubmit>()
                .eq(QuestionSubmit::getUserId, userId)
                .in(QuestionSubmit::getStatus, QuestionSubmitStatusEnum.WAITING.getValue(),
                        QuestionSubmitStatusEnum.RUNNING.getValue()));
        ThrowUtils.throwIf(active >= maxActiveSubmissions, ErrorCode.SUBMIT_RATE_LIMITED,
                "你还有 " + active + " 个提交在排队或判题，判完再交");
        ThrowUtils.throwIf(!attemptCounter.tryAcquire("submit:" + userId, submissionsPerMinute, Duration.ofMinutes(1)),
                ErrorCode.SUBMIT_RATE_LIMITED, "一分钟内最多提交 " + submissionsPerMinute + " 次，歇一会儿再交");
        QuestionSubmit questionSubmit = new QuestionSubmit();
        questionSubmit.setUserId(userId);
        questionSubmit.setQuestionId(questionSubmitAddRequest.getQuestionId());
        questionSubmit.setCode(questionSubmitAddRequest.getCode());
        questionSubmit.setLanguage(language);
        //初始化题目提交状态
        questionSubmit.setStatus(QuestionSubmitStatusEnum.WAITING.getValue());
        questionSubmit.setJudgeInfo("{}");
        boolean save = this.save(questionSubmit);
        if (!save) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "数据插入失败");
        }
        // 提交记录即队列元素：事务提交后通知 JudgeTaskDispatcher 立刻派发（它也会定时轮询，通知丢了也不要紧）
        eventPublisher.publishEvent(new SubmissionQueuedEvent(questionSubmit.getId()));
        return questionSubmit.getId();
    }

    @Override
    public boolean updateStatusIfCurrent(long questionSubmitId,
                                         QuestionSubmitStatusEnum currentStatus,
                                         QuestionSubmitStatusEnum targetStatus,
                                         String judgeInfo) {
        LambdaUpdateWrapper<QuestionSubmit> updateWrapper = new LambdaUpdateWrapper<>();
        updateWrapper.eq(QuestionSubmit::getId, questionSubmitId)
                .eq(QuestionSubmit::getStatus, currentStatus.getValue())
                .eq(QuestionSubmit::getIsDelete, 0)
                .set(QuestionSubmit::getStatus, targetStatus.getValue());
        if (judgeInfo != null) {
            updateWrapper.set(QuestionSubmit::getJudgeInfo, judgeInfo);
        }
        return this.update(updateWrapper);
    }

    @Override
    public boolean finishSubmission(QuestionSubmit submission, QuestionSubmitStatusEnum target, String judgeInfo) {
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> finish(submission, target, judgeInfo) != null));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public QuestionSubmit completeSubmissionAndUpdateStats(QuestionSubmit submission, String judgeInfo) {
        SubmitResult result = finish(submission, QuestionSubmitStatusEnum.SUCCEED, judgeInfo);
        if (result == null) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "题目状态更新错误");
        }
        boolean counted = questionService.incrementJudgeCount(submission.getQuestionId(), result.isAccepted());
        if (!counted) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "题目统计更新错误");
        }
        return getById(submission.getId());
    }

    /**
     * RUNNING → 终态（调用方负责事务）：一条条件 SQL 写状态、判题信息和结果列，写成了再更新这个人这道题的状态。
     * 没写成（已经不是 RUNNING）返回 null
     */
    private SubmitResult finish(QuestionSubmit submission, QuestionSubmitStatusEnum target, String judgeInfo) {
        if (target != QuestionSubmitStatusEnum.SUCCEED && target != QuestionSubmitStatusEnum.FAILED) {
            throw new IllegalArgumentException("不是终态：" + target);
        }
        SubmitResult result = SubmitResult.of(target, judgeInfo);
        LambdaUpdateWrapper<QuestionSubmit> update = new LambdaUpdateWrapper<>();
        update.eq(QuestionSubmit::getId, submission.getId())
                .eq(QuestionSubmit::getStatus, QuestionSubmitStatusEnum.RUNNING.getValue())
                .eq(QuestionSubmit::getIsDelete, 0)
                .set(QuestionSubmit::getStatus, target.getValue())
                .set(QuestionSubmit::getJudgeInfo, judgeInfo)
                .set(QuestionSubmit::getAccepted, result.accepted())
                .set(QuestionSubmit::getTimeMs, result.timeMs())
                .set(QuestionSubmit::getMemoryKb, result.memoryKb())
                .set(QuestionSubmit::getVerdict, result.verdict().name());
        if (!this.update(update)) {
            return null;
        }
        // 第一次通过是第几次提交：这道题的提交里 id 不比它大的（含排队、判题中、判题失败的，和以前学习统计的算法一样）
        Integer attempts = result.isAccepted()
                ? Math.toIntExact(this.count(new QueryWrapper<QuestionSubmit>()
                .eq("userId", submission.getUserId())
                .eq("questionId", submission.getQuestionId())
                .le("id", submission.getId())))
                : null;
        userQuestionStatusMapper.recordJudged(submission.getUserId(), submission.getQuestionId(), submission.getId(),
                submission.getCreateTime(), result.isAccepted(), attempts);
        // 告诉提交人判完了（事务提交后才推），页面再来取结果
        judgeQueueStatus.finished(submission.getId(), submission.getUserId(), target);
        return result;
    }

    @Override
    public QuestionSubmit getNextWaitingSubmission() {
        // 雪花 id 单调递增，等价于提交先后顺序；只取 id 和提交人（领取后推给他），不读代码
        QueryWrapper<QuestionSubmit> queryWrapper = new QueryWrapper<>();
        queryWrapper.select("id", "userId")
                .eq("status", QuestionSubmitStatusEnum.WAITING.getValue())
                .orderByAsc("id")
                .last("LIMIT 1");
        return this.getBaseMapper().selectOne(queryWrapper);
    }

    @Override
    public List<QuestionSubmit> listWaiting(int limit) {
        return this.getBaseMapper().selectList(new QueryWrapper<QuestionSubmit>()
                .select("id", "userId")
                .eq("status", QuestionSubmitStatusEnum.WAITING.getValue())
                .orderByAsc("id")
                .last("LIMIT " + Math.max(1, limit)));
    }

    @Override
    public long countWaiting() {
        return zeroIfNull(this.getBaseMapper().selectCount(new QueryWrapper<QuestionSubmit>()
                .eq("status", QuestionSubmitStatusEnum.WAITING.getValue())));
    }

    @Override
    public boolean claimWaitingSubmission(long questionSubmitId) {
        LambdaUpdateWrapper<QuestionSubmit> updateWrapper = new LambdaUpdateWrapper<>();
        updateWrapper.eq(QuestionSubmit::getId, questionSubmitId)
                .eq(QuestionSubmit::getStatus, QuestionSubmitStatusEnum.WAITING.getValue())
                .eq(QuestionSubmit::getIsDelete, 0)
                .set(QuestionSubmit::getStatus, QuestionSubmitStatusEnum.RUNNING.getValue())
                .setSql("judgeAttempts = judgeAttempts + 1");
        return this.update(updateWrapper);
    }

    @Override
    public boolean requeueRunningSubmission(long questionSubmitId) {
        return updateStatusIfCurrent(questionSubmitId, QuestionSubmitStatusEnum.RUNNING,
                QuestionSubmitStatusEnum.WAITING, null);
    }

    @Override
    public int[] recoverStaleRunningSubmissions(Date staleThreshold, int maxAttempts, String failedJudgeInfo) {
        // 判题最长耗时受沙箱的读取超时约束（不超过卡死阈值减 1 分钟），超时仍是 RUNNING 的只可能是进程中断遗留，
        // 或者判这个提交会把后端弄挂：派过 maxAttempts 次的不再重判，免得每隔几分钟挂一次
        // 判失败的一条条走 finishSubmission：结果列和每人每题的状态要跟着写（这种提交极少）
        List<QuestionSubmit> exhausted = this.list(new LambdaQueryWrapper<QuestionSubmit>()
                .select(QuestionSubmit::getId, QuestionSubmit::getUserId, QuestionSubmit::getQuestionId,
                        QuestionSubmit::getCreateTime)
                .eq(QuestionSubmit::getStatus, QuestionSubmitStatusEnum.RUNNING.getValue())
                .lt(QuestionSubmit::getUpdateTime, staleThreshold)
                .ge(QuestionSubmit::getJudgeAttempts, maxAttempts));
        // 一条写不进去只记日志、接着处理别的，也不耽误下面重新排队：留在 RUNNING 的下一轮再试
        int failed = 0;
        for (QuestionSubmit submission : exhausted) {
            try {
                if (finishSubmission(submission, QuestionSubmitStatusEnum.FAILED, failedJudgeInfo)) {
                    failed++;
                }
            } catch (RuntimeException e) {
                log.error("卡死的提交判失败时出错，questionSubmitId={}", submission.getId(), e);
            }
        }
        LambdaUpdateWrapper<QuestionSubmit> requeueWrapper = new LambdaUpdateWrapper<>();
        requeueWrapper.eq(QuestionSubmit::getStatus, QuestionSubmitStatusEnum.RUNNING.getValue())
                .lt(QuestionSubmit::getUpdateTime, staleThreshold)
                .lt(QuestionSubmit::getJudgeAttempts, maxAttempts)
                .set(QuestionSubmit::getStatus, QuestionSubmitStatusEnum.WAITING.getValue());
        int requeued = this.getBaseMapper().update(null, requeueWrapper);
        return new int[]{requeued, failed};
    }

    /**
     * 获取查询包装类：前端根据用户可能会用到哪些字段查询，传递一个请求对象，返回mybatis框架支持的查询QueryWrapper类
     */
    @Override
    public QueryWrapper<QuestionSubmit> getQueryWrapper(QuestionSubmitQueryRequest questionSubmitQueryRequest) {
        QueryWrapper<QuestionSubmit> queryWrapper = new QueryWrapper<>();
        if (questionSubmitQueryRequest == null) {
            return queryWrapper;
        }
        //考虑用户会用哪些字段来查询
        Long questionId = questionSubmitQueryRequest.getQuestionId();
        Long userId = questionSubmitQueryRequest.getUserId();
        String language = questionSubmitQueryRequest.getLanguage();
        Integer status = questionSubmitQueryRequest.getStatus();
        String sortField = questionSubmitQueryRequest.getSortField();
        String sortOrder = questionSubmitQueryRequest.getSortOrder();
        // 拼接查询条件
        queryWrapper.eq(ObjectUtils.isNotEmpty(questionId), "questionId", questionId);
        queryWrapper.eq(ObjectUtils.isNotEmpty(userId), "userId", userId);
        queryWrapper.eq(StringUtils.isNotEmpty(language), "language", language);
        queryWrapper.eq(QuestionSubmitStatusEnum.getEnumByValue(status) != null, "status", status);
        queryWrapper.eq("isDelete", false);
        queryWrapper.orderBy(SqlUtils.validSortField(sortField), sortOrder.equals(CommonConstant.SORT_ORDER_ASC),
                sortField);
        return queryWrapper;
    }

    @Override
    public QuestionSubmit getByIdAndUserId(long questionSubmitId, long userId) {
        return this.lambdaQuery()
                .eq(QuestionSubmit::getId, questionSubmitId)
                .eq(QuestionSubmit::getUserId, userId)
                .one();
    }

    /**
     * 用于获取实体的封装类
     */
    @Override
    public QuestionSubmitVO getQuestionSubmitVO(QuestionSubmit questionSubmit, User loginUser) {
        QuestionSubmitVO questionSubmitVO = QuestionSubmitVO.objToVo(questionSubmit);
        Long userId = loginUser.getId();
        //脱敏处理：除了当前用户和管理员，其余用户是不允许查看提交代码的
        if (!userId.equals(questionSubmit.getUserId()) && !userService.isAdmin(loginUser)) {
            questionSubmitVO.setCode(null);
        }
        return questionSubmitVO;
    }

    @Override
    public Page<QuestionSubmitSummaryVO> getQuestionSubmitSummaryVOPage(Page<QuestionSubmit> questionSubmitPage) {
        Page<QuestionSubmitSummaryVO> summaryPage = new Page<>(questionSubmitPage.getCurrent(),
                questionSubmitPage.getSize(), questionSubmitPage.getTotal());
        List<QuestionSubmitSummaryVO> summaryList = questionSubmitPage.getRecords().stream()
                .map(QuestionSubmitSummaryVO::objToVo)
                .collect(Collectors.toList());
        summaryPage.setRecords(summaryList);
        return summaryPage;
    }

    // region 提交归档页（全部提交 + 按题目聚合）

    /**
     * 提交归档分页查询（全部提交视图）：判题结果筛选 + 多字段排序，排序在分页前完成。
     */
    @Override
    public Page<QuestionSubmitVO> getQuestionSubmitArchiveVOPage(QuestionSubmitArchiveQueryRequest archiveQueryRequest,
                                                                 User loginUser) {
        ThrowUtils.throwIf(archiveQueryRequest == null || archiveQueryRequest.getCurrent() <= 0
                || archiveQueryRequest.getPageSize() <= 0 || archiveQueryRequest.getPageSize() > MAX_ARCHIVE_PAGE_SIZE,
                ErrorCode.PARAMS_ERROR);
        JudgeResultEnum judgeResult = resolveJudgeResult(archiveQueryRequest.getJudgeResult());
        String sortField = archiveQueryRequest.getSortField();
        ThrowUtils.throwIf(StringUtils.isNotBlank(sortField) && !ARCHIVE_SORT_FIELDS.contains(sortField),
                ErrorCode.PARAMS_ERROR, "排序字段参数错误");
        String actualSortField = StringUtils.isBlank(sortField) ? SORT_FIELD_CREATE_TIME : sortField;
        String sortOrder = resolveArchiveSortOrder(archiveQueryRequest.getSortOrder());
        // 按提交者昵称模糊搜索：先解析用户 id 集合，匹配不到用户直接返回空页
        List<Long> submitterIds = resolveSubmitterIds(archiveQueryRequest.getUserName());
        if (submitterIds != null && submitterIds.isEmpty()) {
            return new Page<>(archiveQueryRequest.getCurrent(), archiveQueryRequest.getPageSize(), 0);
        }
        QueryWrapper<QuestionSubmit> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq(ObjectUtils.isNotEmpty(archiveQueryRequest.getQuestionId()), "questionId",
                archiveQueryRequest.getQuestionId());
        queryWrapper.eq(ObjectUtils.isNotEmpty(archiveQueryRequest.getUserId()), "userId",
                archiveQueryRequest.getUserId());
        queryWrapper.eq(StringUtils.isNotEmpty(archiveQueryRequest.getLanguage()), "language",
                archiveQueryRequest.getLanguage());
        queryWrapper.eq(QuestionSubmitStatusEnum.getEnumByValue(archiveQueryRequest.getStatus()) != null, "status",
                archiveQueryRequest.getStatus());
        queryWrapper.eq("isDelete", false);
        if (submitterIds != null) {
            queryWrapper.in("userId", submitterIds);
        }
        if (judgeResult != JudgeResultEnum.ALL) {
            // 筛选片段为服务端枚举常量，不含客户端输入
            queryWrapper.apply(judgeResult.getSqlFragment());
        }
        // 公开的提交只列已通过的题（待审核、没通过的题是作者自己在试）
        queryWrapper.notInSql("questionId", NOT_APPROVED_QUESTION_IDS);
        // 先只查这一页的 id：计数和排序只读索引（idx_question_result / idx_user_stats），不碰带代码的整行；再按 id 取整行。
        // 整体追加 ORDER BY：方向仅来自白名单
        queryWrapper.select("id");
        queryWrapper.last(buildArchiveOrderBy(actualSortField, sortOrder));
        Page<QuestionSubmit> questionSubmitPage = this.page(
                new Page<>(archiveQueryRequest.getCurrent(), archiveQueryRequest.getPageSize()), queryWrapper);
        questionSubmitPage.setRecords(listInOrder(questionSubmitPage.getRecords().stream()
                .map(QuestionSubmit::getId)
                .toList()));
        return assembleArchiveVOPage(questionSubmitPage);
    }

    /**
     * 按给定的 id 顺序取整行（取不到的跳过）
     */
    private List<QuestionSubmit> listInOrder(List<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<Long, QuestionSubmit> byId = this.listByIds(ids).stream()
                .collect(Collectors.toMap(QuestionSubmit::getId, Function.identity()));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    /**
     * 组装提交归档分页：提交代码对所有登录用户可见（产品决策：公开代码促进学习），
     * 批量补充题目与用户摘要及派生判题结果。（包级可见，便于单元测试）
     */
    Page<QuestionSubmitVO> assembleArchiveVOPage(Page<QuestionSubmit> questionSubmitPage) {
        List<QuestionSubmit> questionSubmitList = questionSubmitPage.getRecords();
        Page<QuestionSubmitVO> questionSubmitVOPage = new Page<>(questionSubmitPage.getCurrent(),
                questionSubmitPage.getSize(), questionSubmitPage.getTotal());
        if (CollUtil.isEmpty(questionSubmitList)) {
            return questionSubmitVOPage;
        }
        Set<Long> questionIds = questionSubmitList.stream()
                .map(QuestionSubmit::getQuestionId)
                .collect(Collectors.toSet());
        Map<Long, Question> questionMap = questionTitles(questionIds);
        Set<Long> userIds = questionSubmitList.stream()
                .map(QuestionSubmit::getUserId)
                .collect(Collectors.toSet());
        Map<Long, User> userMap = userService.listByIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        List<QuestionSubmitVO> questionSubmitVOList = questionSubmitList.stream().map(questionSubmit -> {
            QuestionSubmitVO questionSubmitVO = QuestionSubmitVO.objToVo(questionSubmit);
            JudgeInfo judgeInfo = questionSubmitVO.getJudgeInfo();
            questionSubmitVO.setJudgeResult(JudgeResultEnum.from(questionSubmit.getStatus(),
                    judgeInfo == null ? null : judgeInfo.getMessage()).getValue());
            Question question = questionMap.get(questionSubmit.getQuestionId());
            if (question != null) {
                questionSubmitVO.setQuestionTitle(question.getTitle());
                questionSubmitVO.setQuestionTags(JSONUtil.toList(question.getTags(), String.class));
            }
            User user = userMap.get(questionSubmit.getUserId());
            if (user != null) {
                questionSubmitVO.setUserName(user.getUserName());
                questionSubmitVO.setUserAvatar(user.getUserAvatar());
            }
            return questionSubmitVO;
        }).collect(Collectors.toList());
        questionSubmitVOPage.setRecords(questionSubmitVOList);
        return questionSubmitVOPage;
    }

    /**
     * 提交归档分页查询（按题目聚合视图）：先筛选提交，再按题目聚合排序分页，total 为题目数量。
     */
    @Override
    public Page<QuestionSubmitGroupVO> getQuestionSubmitGroupVOPage(QuestionSubmitGroupQueryRequest groupQueryRequest,
                                                                    User loginUser) {
        ThrowUtils.throwIf(groupQueryRequest == null || groupQueryRequest.getCurrent() <= 0
                        || groupQueryRequest.getPageSize() <= 0 || groupQueryRequest.getPageSize() > 20,
                ErrorCode.PARAMS_ERROR);
        JudgeResultEnum judgeResult = resolveJudgeResult(groupQueryRequest.getJudgeResult());
        String sortField = groupQueryRequest.getSortField();
        ThrowUtils.throwIf(StringUtils.isNotBlank(sortField) && !GROUP_SORT_FIELDS.contains(sortField),
                ErrorCode.PARAMS_ERROR, "排序字段参数错误");
        String actualSortField = StringUtils.isBlank(sortField) ? SORT_FIELD_LATEST_SUBMIT_TIME : sortField;
        String sortOrder = resolveArchiveSortOrder(groupQueryRequest.getSortOrder());
        // 按提交者昵称模糊搜索：先解析用户 id 集合，匹配不到用户直接返回空页
        List<Long> submitterIds = resolveSubmitterIds(groupQueryRequest.getUserName());
        if (submitterIds != null && submitterIds.isEmpty()) {
            return new Page<>(groupQueryRequest.getCurrent(), groupQueryRequest.getPageSize(), 0);
        }
        String judgeResultSql = buildJudgeResultSql(judgeResult);
        Page<QuestionSubmitGroupRow> rowPage = new Page<>(groupQueryRequest.getCurrent(),
                groupQueryRequest.getPageSize());
        // 关闭自动 count：聚合查询的 total 需按题目数统计，改用独立 count 查询
        rowPage.setSearchCount(false);
        this.baseMapper.selectQuestionGroupPage(rowPage, judgeResultSql, groupQueryRequest.getLanguage(),
                groupQueryRequest.getUserId(), submitterIds, buildGroupOrderBy(actualSortField, sortOrder));
        Long total = this.baseMapper.countQuestionGroup(judgeResultSql, groupQueryRequest.getLanguage(),
                groupQueryRequest.getUserId(), submitterIds);
        rowPage.setTotal(total == null ? 0L : total);
        fillGroupRows(rowPage.getRecords());
        List<QuestionSubmitGroupVO> groupVOList = rowPage.getRecords().stream()
                .map(this::getQuestionSubmitGroupVO)
                .collect(Collectors.toList());
        Page<QuestionSubmitGroupVO> groupVOPage = new Page<>(rowPage.getCurrent(), rowPage.getSize(), rowPage.getTotal());
        groupVOPage.setRecords(groupVOList);
        return groupVOPage;
    }

    /**
     * 按题目看的第二段：第一段只给了每道题最近一次提交的 id 和最好成绩，这里按 id 取这一页的提交（最多 20 条）和题目
     */
    private void fillGroupRows(List<QuestionSubmitGroupRow> rows) {
        if (rows.isEmpty()) {
            return;
        }
        Map<Long, QuestionSubmit> latest = listInOrder(rows.stream()
                .map(QuestionSubmitGroupRow::getLatestSubmissionId)
                .toList()).stream()
                .collect(Collectors.toMap(QuestionSubmit::getId, Function.identity()));
        Map<Long, Question> questions = questionTitles(rows.stream()
                .map(QuestionSubmitGroupRow::getQuestionId)
                .collect(Collectors.toSet()));
        for (QuestionSubmitGroupRow row : rows) {
            Question question = questions.get(row.getQuestionId());
            if (question != null) {
                row.setQuestionTitle(question.getTitle());
                row.setQuestionTags(question.getTags());
            }
            QuestionSubmit submission = latest.get(row.getLatestSubmissionId());
            if (submission != null) {
                row.setLatestLanguage(submission.getLanguage());
                row.setLatestCode(submission.getCode());
                row.setLatestStatus(submission.getStatus());
                row.setLatestJudgeInfo(submission.getJudgeInfo());
                row.setLatestSubmitTime(submission.getCreateTime());
            }
        }
    }

    /**
     * 题目的 id、标题、标签（不读题面、题解这些大字段）
     */
    private Map<Long, Question> questionTitles(Collection<Long> questionIds) {
        if (questionIds.isEmpty()) {
            return Map.of();
        }
        return questionService.list(new QueryWrapper<Question>()
                        .select("id", "title", "tags")
                        .in("id", questionIds))
                .stream()
                .collect(Collectors.toMap(Question::getId, Function.identity(), (first, second) -> first));
    }

    /**
     * 校验并解析判题结果筛选（空视为 all）
     */
    private JudgeResultEnum resolveJudgeResult(String judgeResult) {
        JudgeResultEnum judgeResultEnum = JudgeResultEnum.getEnumByValue(judgeResult);
        ThrowUtils.throwIf(StringUtils.isNotBlank(judgeResult) && judgeResultEnum == null,
                ErrorCode.PARAMS_ERROR, "判题结果参数错误");
        return judgeResultEnum == null ? JudgeResultEnum.ALL : judgeResultEnum;
    }

    /**
     * 校验并解析排序顺序（空视为降序）
     */
    private String resolveArchiveSortOrder(String sortOrder) {
        ThrowUtils.throwIf(StringUtils.isNotBlank(sortOrder) && !CommonConstant.SORT_ORDER_ASC.equals(sortOrder)
                        && !CommonConstant.SORT_ORDER_DESC.equals(sortOrder),
                ErrorCode.PARAMS_ERROR, "排序顺序参数错误");
        return StringUtils.isBlank(sortOrder) ? CommonConstant.SORT_ORDER_DESC : sortOrder;
    }

    /**
     * 构建判题结果筛选片段（前导 AND，供聚合 SQL 的 ${} 占位使用）
     */
    private String buildJudgeResultSql(JudgeResultEnum judgeResult) {
        if (judgeResult == null || judgeResult == JudgeResultEnum.ALL) {
            return "";
        }
        return " AND " + judgeResult.getSqlFragment();
    }

    /**
     * 按提交者昵称模糊解析用户 id 集合：昵称为空返回 null（不过滤），未匹配到用户返回空集合
     */
    private List<Long> resolveSubmitterIds(String userName) {
        if (StringUtils.isBlank(userName)) {
            return null;
        }
        return userService.list(Wrappers.<User>lambdaQuery().like(User::getUserName, userName))
                .stream()
                .map(User::getId)
                .collect(Collectors.toList());
    }

    /**
     * 构建归档列表排序：缺失指标排在有值之后，同值按提交时间倒序稳定排序。
     * 按提交时间排就是按 id 排（雪花 id 和提交时间同序），id 是每个索引的最后一列，排序只读索引
     */
    static String buildArchiveOrderBy(String sortField, String sortOrder) {
        String dir = CommonConstant.SORT_ORDER_ASC.equals(sortOrder) ? "ASC" : "DESC";
        if (SORT_FIELD_JUDGE_TIME.equals(sortField)) {
            return buildMetricOrderBy("timeMs", dir);
        }
        if (SORT_FIELD_JUDGE_MEMORY.equals(sortField)) {
            return buildMetricOrderBy("memoryKb", dir);
        }
        return "ORDER BY id " + dir;
    }

    private static String buildMetricOrderBy(String metricColumn, String dir) {
        return "ORDER BY (" + metricColumn + " IS NULL) ASC, " + metricColumn + " " + dir + ", id DESC";
    }

    /**
     * 构建按题目聚合排序：缺失指标排在有值之后，同值按最近提交时间倒序稳定排序（最近一次提交的 id 就是它的时间顺序）
     */
    static String buildGroupOrderBy(String sortField, String sortOrder) {
        String dir = CommonConstant.SORT_ORDER_ASC.equals(sortOrder) ? "ASC" : "DESC";
        if (SORT_FIELD_BEST_TIME.equals(sortField)) {
            return buildGroupMetricOrderBy("bestTime", dir);
        }
        if (SORT_FIELD_BEST_MEMORY.equals(sortField)) {
            return buildGroupMetricOrderBy("bestMemory", dir);
        }
        return "ORDER BY latestSubmissionId " + dir;
    }

    private static String buildGroupMetricOrderBy(String metricColumn, String dir) {
        return "ORDER BY (" + metricColumn + " IS NULL) ASC, " + metricColumn + " " + dir + ", latestSubmissionId DESC";
    }

    /**
     * 聚合行转封装类：解析题目标签与最近一次提交的判题结果
     */
    private QuestionSubmitGroupVO getQuestionSubmitGroupVO(QuestionSubmitGroupRow row) {
        QuestionSubmitGroupVO groupVO = new QuestionSubmitGroupVO();
        groupVO.setQuestionId(row.getQuestionId());
        groupVO.setQuestionTitle(row.getQuestionTitle());
        groupVO.setQuestionTags(JSONUtil.toList(row.getQuestionTags(), String.class));
        groupVO.setLatestResult(JudgeResultEnum.from(row.getLatestStatus(),
                parseJudgeInfoMessage(row.getLatestJudgeInfo())).getValue());
        groupVO.setLatestSubmissionId(row.getLatestSubmissionId());
        groupVO.setLatestLanguage(row.getLatestLanguage());
        groupVO.setLatestCode(row.getLatestCode());
        groupVO.setLatestSubmitTime(row.getLatestSubmitTime());
        groupVO.setBestTime(row.getBestTime());
        groupVO.setBestMemory(row.getBestMemory());
        return groupVO;
    }

    /**
     * 从判题信息 JSON 中提取 message，解析失败时返回 null
     */
    private String parseJudgeInfoMessage(String judgeInfoJson) {
        if (StringUtils.isBlank(judgeInfoJson)) {
            return null;
        }
        try {
            return JSONUtil.parseObj(judgeInfoJson).getStr("message");
        } catch (Exception e) {
            return null;
        }
    }

    // endregion

    @Override
    public QuestionProgressVO getMyQuestionProgress(User loginUser) {
        List<Question> questions = questionService.list(new QueryWrapper<Question>()
                .select("id", "tags")
                .eq("isDelete", false)
                .eq(QuestionServiceImpl.REVIEW_STATUS, QuestionReviewStatusEnum.APPROVED.getValue()));
        List<QuestionProgressRow> rows = this.baseMapper.selectUserQuestionProgress(loginUser.getId());
        return QuestionStats.buildProgress(questions, rows);
    }

    @Override
    public SubmitCalendarVO getMySubmitCalendar(User loginUser, int days) {
        int range = Math.max(MIN_CALENDAR_DAYS, Math.min(MAX_CALENDAR_DAYS, days));
        List<SubmitDayVO> dayList = this.baseMapper.selectUserSubmitDays(loginUser.getId(), range)
                .stream()
                .filter(row -> row.getDay() != null)
                .map(row -> new SubmitDayVO(row.getDay(), toInt(row.getSubmitCount()), toInt(row.getAcceptedCount())))
                .toList();
        SubmitDayRow totals = this.baseMapper.selectUserSubmitTotals(loginUser.getId());
        SubmitCalendarVO vo = new SubmitCalendarVO();
        vo.setDays(dayList);
        vo.setRangeDays(range);
        vo.setTotalSubmits(totals == null ? 0 : toInt(totals.getSubmitCount()));
        vo.setAcceptedSubmits(totals == null ? 0 : toInt(totals.getAcceptedCount()));
        return vo;
    }

    @Override
    public LearningStatsVO getMyLearningStats(User loginUser) {
        long userId = loginUser.getId();
        // 题库里的题只取 id、标题和标签，一次取全，标签统计和最近通过的题都用它，不逐题查
        List<Question> questions = questionService.list(new QueryWrapper<Question>()
                .select("id", "title", "tags")
                .eq("isDelete", false)
                .eq(QuestionServiceImpl.REVIEW_STATUS, QuestionReviewStatusEnum.APPROVED.getValue()));
        Map<Long, Question> questionById = questions.stream()
                .collect(Collectors.toMap(Question::getId, Function.identity(), (first, second) -> first));
        List<FirstAcceptedRow> firstAccepted = this.baseMapper.selectUserFirstAccepted(userId);

        LearningStatsVO vo = new LearningStatsVO();
        vo.setTags(QuestionStats.buildTagProgress(questions,
                this.baseMapper.selectUserQuestionProgress(userId)));
        vo.setLanguages(this.baseMapper.selectUserLanguageStats(userId).stream()
                .map(row -> new LanguageStatVO(row.getLanguage(), languageName(row.getLanguage()),
                        toInt(row.getSubmitCount()), toInt(row.getAcceptedCount()), toInt(row.getSolvedCount())))
                .toList());
        List<FirstAcceptedRow> solved = firstAccepted.stream()
                .filter(row -> questionById.containsKey(row.getQuestionId()))
                .toList();
        Function<FirstAcceptedRow, SolvedQuestionVO> toSolvedVO = row -> {
            Question question = questionById.get(row.getQuestionId());
            return new SolvedQuestionVO(question.getId(), question.getTitle(),
                    QuestionStats.parseTags(question.getTags()), row.getSolvedTime(),
                    languageName(row.getLanguage()), toInt(row.getAttempts()));
        };
        vo.setRecentSolved(solved.stream().limit(RECENT_SOLVED_LIMIT).map(toSolvedVO).toList());
        List<FirstAcceptedRow> firstTry = solved.stream()
                .filter(row -> row.getAttempts() != null && row.getAttempts() == 1)
                .toList();
        vo.setFirstTrySolved(firstTry.size());
        vo.setFirstTryRecent(firstTry.stream().limit(FIRST_TRY_RECENT_LIMIT).map(toSolvedVO).toList());
        Map<Long, Integer> attemptsByQuestion = solved.stream()
                .filter(row -> row.getAttempts() != null)
                .collect(Collectors.toMap(FirstAcceptedRow::getQuestionId, row -> toInt(row.getAttempts()),
                        (first, second) -> first));
        vo.setStuckTags(QuestionStats.buildTagAttempts(questions, attemptsByQuestion, STUCK_TAG_MIN_SOLVED,
                STUCK_TAG_LIMIT));
        vo.setHourCounts(hourCounts(this.baseMapper.selectUserHourCounts(userId, HOUR_STATS_DAYS)));
        vo.setVerdicts(verdictCounts(this.baseMapper.selectUserVerdictCounts(userId)));
        return vo;
    }

    /**
     * 24 个小时各自的提交次数，没提交的小时补 0
     */
    static List<Integer> hourCounts(List<HourCountRow> rows) {
        int[] counts = new int[24];
        for (HourCountRow row : rows) {
            if (row.getHour() != null && row.getHour() >= 0 && row.getHour() < 24) {
                counts[row.getHour()] += toInt(row.getSubmitCount());
            }
        }
        return Arrays.stream(counts).boxed().toList();
    }

    /**
     * 按判题结果归类（verdict 列，判完时按判题消息中英文写法都认地分好），系统错误、认不出的算「其他」；次数从多到少
     */
    static List<VerdictCountVO> verdictCounts(List<VerdictCountRow> rows) {
        Map<String, int[]> counts = new LinkedHashMap<>();
        Map<String, String> texts = new HashMap<>();
        for (VerdictCountRow row : rows) {
            Verdict verdict = verdictOf(row.getVerdict());
            String key = verdict.key();
            texts.putIfAbsent(key, "other".equals(key) ? "其他" : verdict.getText());
            counts.computeIfAbsent(key, ignored -> new int[1])[0] += toInt(row.getSubmitCount());
        }
        return counts.entrySet().stream()
                .filter(entry -> entry.getValue()[0] > 0)
                .map(entry -> new VerdictCountVO(entry.getKey(), texts.get(entry.getKey()), entry.getValue()[0]))
                .sorted(Comparator.comparing(VerdictCountVO::getCount).reversed())
                .toList();
    }

    private static Verdict verdictOf(String name) {
        try {
            return name == null ? Verdict.UNKNOWN : Verdict.valueOf(name);
        } catch (IllegalArgumentException e) {
            return Verdict.UNKNOWN;
        }
    }

    /**
     * 语言的显示名；已经不支持的语言（历史提交里可能有）就用标识本身
     */
    private static String languageName(String language) {
        QuestionSubmitLanguageEnum languageEnum = QuestionSubmitLanguageEnum.getEnumByValue(language);
        return languageEnum == null ? language : languageEnum.getText();
    }

    private static int toInt(Long value) {
        return value == null ? 0 : (int) Math.min(Integer.MAX_VALUE, Math.max(0, value));
    }

    @Override
    public List<Long> listSolvedQuestionIds(long userId) {
        return this.baseMapper.selectUserQuestionProgress(userId)
                .stream()
                .filter(row -> row.getAccepted() != null && row.getAccepted() > 0)
                .map(QuestionProgressRow::getQuestionId)
                .toList();
    }

    @Override
    public ShareStats getShareStats(User loginUser) {
        long userId = loginUser.getId();
        Map<String, Integer> submitsByDay = new HashMap<>();
        this.baseMapper.selectUserSubmitDays(userId, MAX_CALENDAR_DAYS).stream()
                .filter(row -> row.getDay() != null)
                .forEach(row -> submitsByDay.merge(row.getDay(), toInt(row.getSubmitCount()), Integer::sum));
        LocalDate today = LocalDate.now();
        List<Integer> weekDays = new ArrayList<>();
        for (int back = SHARE_WEEK_DAYS - 1; back >= 0; back--) {
            weekDays.add(submitsByDay.getOrDefault(today.minusDays(back).toString(), 0));
        }
        Date weekStart = Date.from(today.minusDays(SHARE_WEEK_DAYS - 1L).atStartOfDay(ZoneId.systemDefault())
                .toInstant());
        int weekSolved = (int) this.baseMapper.selectUserFirstAccepted(userId).stream()
                .filter(row -> row.getSolvedTime() != null && !row.getSolvedTime().before(weekStart))
                .count();
        List<Integer> calendarDays = new ArrayList<>();
        for (int back = SHARE_CALENDAR_DAYS - 1; back >= 0; back--) {
            calendarDays.add(submitsByDay.getOrDefault(today.minusDays(back).toString(), 0));
        }
        // 按难度的通过数和学习统计、个人主页一样，只算题库里（审核通过、没删）的题
        List<Question> questions = questionService.list(new QueryWrapper<Question>()
                .select("id", "tags")
                .eq("isDelete", false)
                .eq(QuestionServiceImpl.REVIEW_STATUS, QuestionReviewStatusEnum.APPROVED.getValue()));
        DifficultyCountVO solved = QuestionStats.buildProgress(questions,
                this.baseMapper.selectUserQuestionProgress(userId)).getSolved();
        return new ShareStats(solved.getAll(), currentStreak(submitsByDay.keySet(), today), weekSolved,
                weekDays.stream().mapToInt(Integer::intValue).sum(), weekDays, solved, today.toString(),
                calendarDays);
    }

    @Override
    public SolvedRecordVO getSolvedRecord(long userId) {
        List<Question> questions = questionService.list(new QueryWrapper<Question>()
                .select("id", "title", "tags")
                .eq("isDelete", false)
                .eq(QuestionServiceImpl.REVIEW_STATUS, QuestionReviewStatusEnum.APPROVED.getValue()));
        Map<Long, Question> questionById = questions.stream()
                .collect(Collectors.toMap(Question::getId, Function.identity(), (first, second) -> first));
        List<QuestionProgressRow> progressRows = this.baseMapper.selectUserQuestionProgress(userId);
        SolvedRecordVO vo = new SolvedRecordVO();
        // 按难度只要总数和通过数，不带每道题的状态（做过没过的也在里面）
        QuestionProgressVO progress = QuestionStats.buildProgress(questions, progressRows);
        vo.setTotal(progress.getTotal());
        vo.setSolved(progress.getSolved());
        vo.setTags(QuestionStats.buildTagProgress(questions, progressRows).stream()
                .filter(tag -> tag.getSolved() != null && tag.getSolved() > 0)
                .sorted(Comparator.comparing(TagProgressVO::getSolved).reversed())
                .limit(HOME_TAG_LIMIT)
                .map(tag -> new TagProgressVO(tag.getTag(), tag.getTotal(), tag.getSolved(), null))
                .toList());
        vo.setLanguages(this.baseMapper.selectUserLanguageStats(userId).stream()
                .filter(row -> toInt(row.getSolvedCount()) > 0)
                .sorted(Comparator.comparing((LanguageStatRow row) -> toInt(row.getSolvedCount())).reversed())
                .limit(HOME_LANGUAGE_LIMIT)
                .map(row -> new LanguageStatVO(row.getLanguage(), languageName(row.getLanguage()), null, null,
                        toInt(row.getSolvedCount())))
                .toList());
        vo.setRecentSolved(this.baseMapper.selectUserFirstAccepted(userId).stream()
                .filter(row -> questionById.containsKey(row.getQuestionId()))
                .limit(HOME_RECENT_LIMIT)
                .map(row -> {
                    Question question = questionById.get(row.getQuestionId());
                    return new SolvedQuestionVO(question.getId(), question.getTitle(),
                            QuestionStats.parseTags(question.getTags()), row.getSolvedTime(),
                            languageName(row.getLanguage()), null);
                })
                .toList());
        List<SubmitDayVO> days = this.baseMapper.selectUserSubmitDays(userId, HOME_CALENDAR_DAYS).stream()
                .filter(row -> row.getDay() != null)
                .map(row -> new SubmitDayVO(row.getDay(), toInt(row.getSubmitCount()), toInt(row.getAcceptedCount())))
                .toList();
        SubmitCalendarVO calendar = new SubmitCalendarVO();
        calendar.setDays(days);
        calendar.setRangeDays(HOME_CALENDAR_DAYS);
        calendar.setTotalSubmits(days.stream().mapToInt(SubmitDayVO::getSubmitCount).sum());
        calendar.setAcceptedSubmits(days.stream().mapToInt(SubmitDayVO::getAcceptedCount).sum());
        vo.setCalendar(calendar);
        Set<String> activeDays = days.stream().filter(day -> day.getSubmitCount() > 0)
                .map(SubmitDayVO::getDate).collect(Collectors.toSet());
        vo.setActiveDays(activeDays.size());
        vo.setStreak(currentStreak(activeDays, LocalDate.now()));
        return vo;
    }

    /**
     * 连续做题天数：今天做了就从今天往前数；今天还没做但昨天做了，也算还在连续（和前端学习统计页一样）
     *
     * @param activeDays 有提交的日子，yyyy-MM-dd
     */
    static int currentStreak(Set<String> activeDays, LocalDate today) {
        LocalDate cursor = activeDays.contains(today.toString()) ? today : today.minusDays(1);
        int streak = 0;
        while (activeDays.contains(cursor.toString())) {
            streak++;
            cursor = cursor.minusDays(1);
        }
        return streak;
    }

    @Override
    public Map<Long, String> questionStatuses(long userId, Collection<Long> questionIds) {
        Map<Long, String> statuses = new HashMap<>();
        if (questionIds == null || questionIds.isEmpty()) {
            return statuses;
        }
        Set<Long> wanted = new HashSet<>(questionIds);
        for (QuestionProgressRow row : this.baseMapper.selectUserQuestionProgress(userId)) {
            if (wanted.contains(row.getQuestionId())) {
                statuses.put(row.getQuestionId(), QuestionStats.statusOf(row));
            }
        }
        return statuses;
    }

    @Override
    public Map<Long, Long> countSolvedByUsers(Collection<Long> userIds) {
        Map<Long, Long> counts = new HashMap<>();
        if (userIds == null || userIds.isEmpty()) {
            return counts;
        }
        userIds.forEach(id -> counts.put(id, 0L));
        this.baseMapper.selectSolvedCounts(new HashSet<>(userIds))
                .forEach(row -> counts.put(row.getUserId(), row.getSolved() == null ? 0L : row.getSolved()));
        return counts;
    }

    /**
     * 获取提交的指标排名数据：实时统计同题同语言、通过（Accepted）且指标有效的提交（含已通过的本人的提交），
     * 返回人群总数与指标大于等于本次提交（含本人与持平）的数量，比例由前端计算展示。
     * "超过"按不快于本次提交计：首次提交为 1/1（超过 100%），只要本人有指标就必有数据。
     */
    @Override
    public QuestionSubmitRankVO getQuestionSubmitRank(long submissionId) {
        QuestionSubmit questionSubmit = this.getById(submissionId);
        if (questionSubmit == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR);
        }
        JudgeInfo judgeInfo = StringUtils.isBlank(questionSubmit.getJudgeInfo())
                ? null : JSONUtil.toBean(questionSubmit.getJudgeInfo(), JudgeInfo.class);
        Long time = judgeInfo == null ? null : judgeInfo.getTime();
        Long memory = judgeInfo == null ? null : judgeInfo.getMemory();
        QuestionSubmitRankVO rankVO = new QuestionSubmitRankVO();
        rankVO.setSubmissionId(questionSubmit.getId());
        rankVO.setQuestionId(questionSubmit.getQuestionId());
        rankVO.setLanguage(questionSubmit.getLanguage());
        rankVO.setTime(time);
        rankVO.setMemory(memory);
        if (time == null && memory == null) {
            // 无有效指标（待判题/编译失败等），无对比数据
            return rankVO;
        }
        QuestionSubmitRankStatsRow statsRow = this.baseMapper.selectQuestionLanguageRankStats(
                questionSubmit.getQuestionId(), questionSubmit.getLanguage(), time, memory);
        if (statsRow == null) {
            return rankVO;
        }
        if (time != null) {
            rankVO.setTimeTotal(zeroIfNull(statsRow.getTimeTotal()));
            rankVO.setTimeBeaten(zeroIfNull(statsRow.getTimeBeaten()));
        }
        if (memory != null) {
            rankVO.setMemoryTotal(zeroIfNull(statsRow.getMemoryTotal()));
            rankVO.setMemoryBeaten(zeroIfNull(statsRow.getMemoryBeaten()));
        }
        return rankVO;
    }

    /**
     * 获取提交的排队状态：状态按主键只取 id 和 status；前方人数和队列总长用调度器在内存里记的排队快照算
     * （JudgeQueueStatus），不再每次 COUNT 提交表。队列按 id 升序派发，前方人数与实际派发顺序一致；
     * 非待判题状态不在队列中，前方人数为 0。
     */
    @Override
    public QuestionSubmitQueueStatusVO getQuestionSubmitQueueStatus(long submissionId) {
        QuestionSubmit questionSubmit = this.getBaseMapper().selectOne(new QueryWrapper<QuestionSubmit>()
                .select("id", "status")
                .eq("id", submissionId));
        if (questionSubmit == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR);
        }
        return judgeQueueStatus.statusOf(questionSubmit.getId(), questionSubmit.getStatus());
    }

}




