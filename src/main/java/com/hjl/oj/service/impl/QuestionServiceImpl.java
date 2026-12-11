package com.hjl.oj.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.constant.CommonConstant;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.mapper.QuestionMapper;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.QuestionQueryRequest;
import com.hjl.oj.model.dto.question.QuestionReviewRequest;
import com.hjl.oj.model.dto.question.QuestionStarterCodeSaveRequest;
import com.hjl.oj.model.entity.Notification;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.enums.ImagePurposeEnum;
import com.hjl.oj.model.enums.NotificationResultEnum;
import com.hjl.oj.model.enums.NotificationTypeEnum;
import com.hjl.oj.model.enums.QuestionDifficultyEnum;
import com.hjl.oj.model.enums.QuestionReviewStatusEnum;
import com.hjl.oj.model.entity.QuestionStarterCode;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import com.hjl.oj.model.vo.QuestionStarterCodeVO;
import com.hjl.oj.model.vo.QuestionTagVO;
import com.hjl.oj.model.vo.QuestionVO;
import com.hjl.oj.model.vo.UserVO;
import com.hjl.oj.service.ImageRefService;
import com.hjl.oj.service.NotificationService;
import com.hjl.oj.service.QuestionJudgeCaseService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.QuestionStarterCodeService;
import com.hjl.oj.service.UserService;
import com.hjl.oj.utils.QuestionStats;
import com.hjl.oj.utils.SqlUtils;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class QuestionServiceImpl extends ServiceImpl<QuestionMapper, Question> implements QuestionService {

    /**
     * 审核状态的列名（查询时用）
     */
    public static final String REVIEW_STATUS = "reviewStatus";

    static final int MAX_REVIEW_MESSAGE_LENGTH = 200;

    /**
     * 标签统计在内存里最多留多久：题目增删改、审核时会清掉，这个只是兜底（比如直接改了库）
     */
    static final long TAG_STATS_TTL_MS = Duration.ofMinutes(10).toMillis();

    private record CachedTags(List<QuestionTagVO> tags, long expiresAt) {
    }

    private volatile CachedTags cachedTags;

    /**
     * 每清一次加一：算的时候被清过，算出来的就是旧的，不存
     */
    private final AtomicLong tagStatsVersion = new AtomicLong();

    @Resource
    private UserService userService;

    @Resource
    private QuestionStarterCodeService questionStarterCodeService;

    @Resource
    private QuestionJudgeCaseService questionJudgeCaseService;

    @Resource
    private ImageRefService imageRefService;

    @Resource
    private NotificationService notificationService;

    /**
     * 题面、题解的字数上限。两列都是 TEXT（最多 65535 字节），全是中文（3 字节一个）也存得下；
     * 题解还会原样放进鸭鸭的系统提示词，再长就太占上下文了
     */
    static final int MAX_TEXT_LENGTH = 20_000;

    /**
     * 判断传入的用例参数是否合法
     */
    @Override
    public void validQuestion(Question question, boolean add) {
        if (question == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }

        String title = question.getTitle();
        String content = question.getContent();
        String tags = question.getTags();
        String answer = question.getAnswer();
        String judgeConfig = question.getJudgeConfig();
        String judgeCase = question.getJudgeCase();

        // 创建时，参数不能为空
        if (add) {
            ThrowUtils.throwIf(StringUtils.isAnyBlank(title, content, tags), ErrorCode.PARAMS_ERROR);
            ThrowUtils.throwIf(StringUtils.isBlank(judgeCase),
                    ErrorCode.PARAMS_ERROR, "判题用例不能为空");
        }
        // 有参数则校验
        if (StringUtils.isNotBlank(title) && title.length() > 80) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "标题过长");
        }
        if (StringUtils.isNotBlank(content) && content.length() > MAX_TEXT_LENGTH) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "题面最多 " + MAX_TEXT_LENGTH / 10_000 + " 万字");
        }
        if (StringUtils.isNotBlank(answer) && answer.length() > MAX_TEXT_LENGTH) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "题解最多 " + MAX_TEXT_LENGTH / 10_000 + " 万字");
        }
        if (StringUtils.isNotBlank(judgeConfig) && judgeConfig.length() > 8192) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "判断配置过长");
        }
        if (StringUtils.isNotBlank(judgeCase) && judgeCase.length() > 8192) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "判断用例过长");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public long createQuestionWithStarterCodes(Question question,
                                               List<QuestionStarterCodeSaveRequest> starterCodeList,
                                               JudgeCaseConfig judgeCaseConfig,
                                               QuestionJudgeCaseService.SavePlan casePlan) {
        ThrowUtils.throwIf(casePlan == null, ErrorCode.PARAMS_ERROR, "判题用例不能为空");
        List<QuestionStarterCode> starterCodes = questionStarterCodeService
                .normalizeStarterCodes(starterCodeList, judgeCaseConfig);
        boolean saved = this.save(question);
        ThrowUtils.throwIf(!saved, ErrorCode.OPERATION_ERROR, "题目保存失败");
        clearTagStats();
        questionStarterCodeService.replaceStarterCodes(question.getId(), starterCodes);
        questionJudgeCaseService.apply(question.getId(), casePlan);
        imageRefService.syncRefs(ImagePurposeEnum.QUESTION, question.getId(), question.getContent(),
                question.getAnswer());
        return question.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateQuestionWithStarterCodes(Question question,
                                                  List<QuestionStarterCodeSaveRequest> starterCodeList,
                                                  JudgeCaseConfig judgeCaseConfig,
                                                  QuestionJudgeCaseService.SavePlan casePlan) {
        List<QuestionStarterCode> starterCodes = null;
        if (starterCodeList != null) {
            starterCodes = questionStarterCodeService.normalizeStarterCodes(starterCodeList, judgeCaseConfig);
        }
        boolean hasQuestionUpdates = ObjectUtils.anyNotNull(
                question.getTitle(),
                question.getContent(),
                question.getTags(),
                question.getAnswer(),
                question.getJudgeConfig(),
                question.getJudgeCase(),
                question.getStandardLanguage(),
                question.getStandardCode(),
                question.getReviewStatus());
        ThrowUtils.throwIf(!hasQuestionUpdates && starterCodes == null && casePlan == null,
                ErrorCode.PARAMS_ERROR, "没有需要更新的内容");
        if (hasQuestionUpdates) {
            boolean updated = this.updateById(question);
            ThrowUtils.throwIf(!updated, ErrorCode.OPERATION_ERROR, "题目更新失败");
            clearTagStats();
        }
        if (question.getContent() != null || question.getAnswer() != null) {
            // 只改了题面或题解中的一个时，另一个从库里取，引用按两者一起算
            Question saved = this.getById(question.getId());
            imageRefService.syncRefs(ImagePurposeEnum.QUESTION, question.getId(),
                    saved == null ? question.getContent() : saved.getContent(),
                    saved == null ? question.getAnswer() : saved.getAnswer());
        }
        if (starterCodes != null) {
            questionStarterCodeService.replaceStarterCodes(question.getId(), starterCodes);
        }
        if (casePlan != null) {
            questionJudgeCaseService.apply(question.getId(), casePlan);
        }
        return true;
    }

    @Override
    public boolean incrementJudgeCount(long questionId, boolean accepted) {
        if (questionId <= 0) {
            return false;
        }
        LambdaUpdateWrapper<Question> updateWrapper = new LambdaUpdateWrapper<>();
        updateWrapper.eq(Question::getId, questionId)
                .eq(Question::getIsDelete, 0)
                .setSql(accepted
                        ? "submitNum = submitNum + 1, acceptedNum = acceptedNum + 1, updateTime = updateTime"
                        : "submitNum = submitNum + 1, updateTime = updateTime");
        return this.update(updateWrapper);
    }

    @Override
    public QuestionStarterCodeVO getQuestionStarterCodeVO(long questionId, String language, User user) {
        ThrowUtils.throwIf(questionId <= 0, ErrorCode.PARAMS_ERROR);
        ThrowUtils.throwIf(QuestionSubmitLanguageEnum.getEnumByValue(language) == null,
                ErrorCode.PARAMS_ERROR, "编程语言错误");
        getVisibleQuestion(questionId, user);
        QuestionStarterCode starterCode = questionStarterCodeService
                .getByQuestionIdAndLanguage(questionId, language);
        ThrowUtils.throwIf(starterCode == null, ErrorCode.NOT_FOUND_ERROR, "初始代码模板不存在");
        return QuestionStarterCodeVO.objToVo(starterCode);
    }

    @Override
    public List<QuestionStarterCodeVO> listQuestionStarterCodeVO(long questionId, User user) {
        ThrowUtils.throwIf(questionId <= 0, ErrorCode.PARAMS_ERROR);
        getVisibleQuestion(questionId, user);
        Map<String, QuestionStarterCode> starterCodeMap = questionStarterCodeService.listByQuestionId(questionId)
                .stream()
                .collect(Collectors.toMap(QuestionStarterCode::getLanguage, Function.identity()));
        ThrowUtils.throwIf(starterCodeMap.size() != QuestionSubmitLanguageEnum.values().length,
                ErrorCode.NOT_FOUND_ERROR, "初始代码模板不完整");
        return Stream.of(QuestionSubmitLanguageEnum.values())
                .map(language -> starterCodeMap.get(language.getValue()))
                .map(starterCode -> {
                    ThrowUtils.throwIf(starterCode == null, ErrorCode.NOT_FOUND_ERROR, "初始代码模板不完整");
                    return QuestionStarterCodeVO.objToVo(starterCode);
                })
                .collect(Collectors.toList());
    }

    @Override
    public List<QuestionTagVO> listTagStats() {
        CachedTags cached = cachedTags;
        long now = System.currentTimeMillis();
        if (cached != null && cached.expiresAt() > now) {
            return cached.tags();
        }
        long version = tagStatsVersion.get();
        List<Question> questions = this.list(new QueryWrapper<Question>()
                .select("id", "tags")
                .eq("isDelete", false)
                .eq(REVIEW_STATUS, QuestionReviewStatusEnum.APPROVED.getValue()));
        List<QuestionTagVO> tags = List.copyOf(QuestionStats.countTags(questions));
        if (tagStatsVersion.get() == version) {
            cachedTags = new CachedTags(tags, now + TAG_STATS_TTL_MS);
        }
        return tags;
    }

    @Override
    public void clearTagStats() {
        tagStatsVersion.incrementAndGet();
        cachedTags = null;
        // 事务里：提交之前别的请求可能又按旧数据算了一遍存起来，提交后再清一次
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    tagStatsVersion.incrementAndGet();
                    cachedTags = null;
                }
            });
        }
    }

    /**
     * 获取查询包装类：前端根据用户可能会用到哪些字段查询，传递一个请求对象，返回mybatis框架支持的查询QueryWrapper类
     */
    @Override
    public QueryWrapper<Question> getQueryWrapper(QuestionQueryRequest questionQueryRequest) {
        QueryWrapper<Question> queryWrapper = new QueryWrapper<>();
        if (questionQueryRequest == null) {
            return queryWrapper;
        }
        //考虑用户会用哪些字段来查询
        Long id = questionQueryRequest.getId();
        Long userId = questionQueryRequest.getUserId();
        String title = questionQueryRequest.getTitle();
        String content = questionQueryRequest.getContent();
        List<String> tags = questionQueryRequest.getTags();
        String answer = questionQueryRequest.getAnswer();
        String sortField = questionQueryRequest.getSortField();
        String sortOrder = questionQueryRequest.getSortOrder();

        // 拼接查询条件
        queryWrapper.like(StringUtils.isNotBlank(title), "title", title);
        queryWrapper.like(StringUtils.isNotBlank(content), "content", content);
        queryWrapper.like(StringUtils.isNotBlank(answer), "answer", answer);
        if (CollUtil.isNotEmpty(tags)) {
            for (String tag : tags) {
                queryWrapper.like("tags", "\"" + tag + "\"");
            }
        }
        // 难度标签可能写成 easy 或 简单，两种都匹配
        QuestionDifficultyEnum.fromTag(questionQueryRequest.getDifficulty()).ifPresent(difficulty ->
                queryWrapper.and(wrapper -> wrapper
                        .like("tags", "\"" + difficulty.getValue() + "\"")
                        .or()
                        .like("tags", "\"" + difficulty.getText() + "\"")));
        queryWrapper.eq(ObjectUtils.isNotEmpty(id), "id", id);
        queryWrapper.eq(ObjectUtils.isNotEmpty(userId), "userId", userId);
        Integer reviewStatus = questionQueryRequest.getReviewStatus();
        queryWrapper.eq(reviewStatus != null, REVIEW_STATUS, reviewStatus);
        queryWrapper.eq("isDelete", false);
        queryWrapper.orderBy(SqlUtils.validSortField(sortField), sortOrder.equals(CommonConstant.SORT_ORDER_ASC),
                sortField);
        return queryWrapper;
    }

    /**
     * 用于获取实体的封装类
     */
    @Override
    public QuestionVO getQuestionVO(Question question, HttpServletRequest request) {
        QuestionVO questionVO = QuestionVO.objToVo(question);
        //关联查询用户信息
        Long userId = question.getUserId();
        User user = null;
        if (userId != null && userId > 0) {
            user = userService.getById(userId);
        }
        UserVO userVO = userService.getUserVO(user);
        questionVO.setUserVO(userVO);
        return questionVO;
    }

    @Override
    public Page<QuestionVO> getQuestionVOPage(Page<Question> questionPage, HttpServletRequest request) {
        List<Question> questionList = questionPage.getRecords();
        Page<QuestionVO> questionVOPage = new Page<>(questionPage.getCurrent(), questionPage.getSize(), questionPage.getTotal());
        if (CollUtil.isEmpty(questionList)) {
            return questionVOPage;
        }
        // 1. 关联查询用户信息
        Set<Long> userIdSet = questionList.stream().map(Question::getUserId).collect(Collectors.toSet());
        Map<Long, User> userIdUserMap = userService.listByIds(userIdSet).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        // 填充信息
        List<QuestionVO> questionVOList = questionList.stream().map(question -> {
            QuestionVO questionVO = QuestionVO.objToVo(question);
            Long userId = question.getUserId();
            User user = null;
            if (userIdUserMap.containsKey(userId)) {
                user = userIdUserMap.get(userId);
            }
            questionVO.setUserVO(userService.getUserVO(user));
            return questionVO;
        }).collect(Collectors.toList());
        questionVOPage.setRecords(questionVOList);
        return questionVOPage;
    }


    // region 审核

    @Override
    public Question getForVisibility(long questionId) {
        return this.getOne(new QueryWrapper<Question>().select("id", "userId", REVIEW_STATUS).eq("id", questionId));
    }

    @Override
    public boolean isVisibleTo(Question question, User user) {
        if (question == null) {
            return false;
        }
        if (QuestionReviewStatusEnum.isApproved(question.getReviewStatus())) {
            return true;
        }
        return user != null && (Objects.equals(question.getUserId(), user.getId()) || userService.isAdmin(user));
    }

    @Override
    public Question getVisibleQuestion(long questionId, User user) {
        Question question = questionId > 0 ? this.getById(questionId) : null;
        ThrowUtils.throwIf(!isVisibleTo(question, user), ErrorCode.NOT_FOUND_ERROR, "题目不存在");
        return question;
    }

    @Override
    public void initReview(Question question, User creator) {
        if (userService.isAdmin(creator)) {
            question.setReviewStatus(QuestionReviewStatusEnum.APPROVED.getValue());
            question.setReviewerId(creator.getId());
            question.setReviewTime(new Date());
        } else {
            question.setReviewStatus(QuestionReviewStatusEnum.PENDING.getValue());
        }
    }

    @Override
    public boolean reviewAfterEdit(Question old, Question update, List<QuestionStarterCodeSaveRequest> starterCodeList,
                                   JudgeCaseConfig judgeCaseConfig, boolean casesChanged, User editor) {
        if (userService.isAdmin(editor)) {
            return Objects.equals(old.getReviewStatus(), QuestionReviewStatusEnum.PENDING.getValue());
        }
        // 已通过的只有改了要紧的内容才重新审；待审核、没通过的改了就是（重新）提交
        if (QuestionReviewStatusEnum.isApproved(old.getReviewStatus()) && !casesChanged
                && !contentChanged(old, update, starterCodeList, judgeCaseConfig)) {
            return false;
        }
        update.setReviewStatus(QuestionReviewStatusEnum.PENDING.getValue());
        return true;
    }

    /**
     * 题面、答案、判题配置、参数定义、初始代码有没有改（标签、标程不算；用例由调用方另算）。update 里为 null 的字段表示不改
     */
    private boolean contentChanged(Question old, Question update, List<QuestionStarterCodeSaveRequest> starterCodeList,
                                   JudgeCaseConfig judgeCaseConfig) {
        if (changed(update.getTitle(), old.getTitle()) || changed(update.getContent(), old.getContent())
                || changed(update.getAnswer(), old.getAnswer())
                || changed(update.getJudgeConfig(), old.getJudgeConfig())
                || changed(update.getJudgeCase(), old.getJudgeCase())) {
            return true;
        }
        if (starterCodeList == null) {
            return false;
        }
        Map<String, String> before = questionStarterCodeService.listByQuestionId(old.getId()).stream()
                .collect(Collectors.toMap(QuestionStarterCode::getLanguage, QuestionStarterCode::getStarterCode,
                        (first, second) -> first));
        Map<String, String> after = questionStarterCodeService.normalizeStarterCodes(starterCodeList, judgeCaseConfig)
                .stream()
                .collect(Collectors.toMap(QuestionStarterCode::getLanguage, QuestionStarterCode::getStarterCode,
                        (first, second) -> first));
        return !before.equals(after);
    }

    private static boolean changed(String newValue, String oldValue) {
        return newValue != null && !newValue.equals(oldValue);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean review(QuestionReviewRequest request, User admin) {
        ThrowUtils.throwIf(request == null || request.getId() == null || request.getApproved() == null,
                ErrorCode.PARAMS_ERROR);
        Question question = this.getById(request.getId());
        ThrowUtils.throwIf(question == null, ErrorCode.NOT_FOUND_ERROR, "题目不存在");
        boolean approved = request.getApproved();
        String message = StringUtils.trimToNull(request.getMessage());
        if (!approved) {
            ThrowUtils.throwIf(message == null, ErrorCode.PARAMS_ERROR, "写一下没通过的理由");
            ThrowUtils.throwIf(message.length() > MAX_REVIEW_MESSAGE_LENGTH, ErrorCode.PARAMS_ERROR,
                    "理由最多 " + MAX_REVIEW_MESSAGE_LENGTH + " 个字");
        }
        // 审核不算作者改了题：更新时间保持不变
        boolean updated = this.update(new UpdateWrapper<Question>()
                .eq("id", question.getId())
                .set(REVIEW_STATUS, approved
                        ? QuestionReviewStatusEnum.APPROVED.getValue()
                        : QuestionReviewStatusEnum.REJECTED.getValue())
                .set("reviewMessage", approved ? null : message)
                .set("reviewerId", admin.getId())
                .set("reviewTime", new Date())
                .setSql("updateTime = updateTime"));
        if (updated) {
            clearTagStats();
            notifyAuthor(question, approved, message, admin);
        }
        return updated;
    }

    /**
     * 告诉作者审核结果：管理员审自己的题、通过一道本来就通过了的题都不发；通过以后又驳回的说「下架」
     */
    private void notifyAuthor(Question question, boolean approved, String message, User admin) {
        Long authorId = question.getUserId();
        boolean wasApproved = Objects.equals(question.getReviewStatus(), QuestionReviewStatusEnum.APPROVED.getValue());
        if (authorId == null || authorId.equals(admin.getId()) || (approved && wasApproved)) {
            return;
        }
        NotificationResultEnum result = approved ? NotificationResultEnum.APPROVED
                : wasApproved ? NotificationResultEnum.REMOVED : NotificationResultEnum.REJECTED;
        Notification notification = Notification.of(authorId, NotificationTypeEnum.REVIEW, result,
                question.getId());
        notification.setQuestionId(question.getId());
        notification.setTitle(question.getTitle());
        notification.setContent(approved ? null : message);
        notificationService.send(List.of(notification));
    }

    @Override
    public long countPendingReview() {
        return this.count(new QueryWrapper<Question>()
                .eq(REVIEW_STATUS, QuestionReviewStatusEnum.PENDING.getValue()));
    }

    // endregion
}
