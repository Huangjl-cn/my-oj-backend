package com.hjl.oj.controller;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hjl.oj.account.AttemptCounter;
import com.hjl.oj.annotation.AuthCheck;
import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.DeleteRequest;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.common.ResultUtils;
import com.hjl.oj.constant.CommonConstant;
import com.hjl.oj.constant.UserConstant;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.model.dto.question.*;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitAddRequest;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitArchiveQueryRequest;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitGroupQueryRequest;
import com.hjl.oj.model.dto.questionsubmit.QuestionSubmitQueryRequest;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.vo.QuestionSubmitVO;
import com.hjl.oj.model.enums.QuestionSubmitStatusEnum;
import com.hjl.oj.model.entity.QuestionSubmit;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ImagePurposeEnum;
import com.hjl.oj.model.enums.JudgeValueTypeEnum;
import com.hjl.oj.model.enums.QuestionReviewStatusEnum;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import com.hjl.oj.model.vo.*;
import com.hjl.oj.service.ImageRefService;
import com.hjl.oj.service.JudgeCaseDataService;
import com.hjl.oj.service.QuestionJudgeCaseService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.QuestionSubmitService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.stream.Stream;

/**
 * 题目接口
 */
@RestController
@RequestMapping("/question")
@Slf4j
public class QuestionController {

    /**
     * 每人每分钟最多取几次出错用例的全文
     */
    private static final int CASE_DOWNLOADS_PER_MINUTE = 20;

    /**
     * 全站同时在取出错用例全文的请求数
     */
    private final Semaphore caseDownloads = new Semaphore(2);

    @Resource
    private QuestionService questionService;

    @Resource
    private AttemptCounter attemptCounter;

    @Resource
    private UserService userService;

    @Resource
    private QuestionSubmitService questionSubmitService;

    @Resource
    private JudgeCaseDataService judgeCaseDataService;

    @Resource
    private QuestionJudgeCaseService questionJudgeCaseService;

    @Resource
    private ImageRefService imageRefService;

    /**
     * 标程代码的长度上限
     */
    private static final int MAX_STANDARD_CODE_CHARS = 64 * 1024;

    // region 增删改查

    /**
     * 获取后端支持的编程语言
     */
    @GetMapping("/supported-languages")
    public BaseResponse<List<SupportedLanguageVO>> getSupportedLanguages() {
        List<SupportedLanguageVO> supportedLanguages = Stream.of(QuestionSubmitLanguageEnum.values())
                .map(language -> new SupportedLanguageVO(language.getText(), language.getValue()))
                .toList();
        return ResultUtils.success(supportedLanguages);
    }

    /**
     * 获取后端支持的判题值类型
     */
    @GetMapping("/supported-judge-types")
    public BaseResponse<List<SupportedJudgeTypeVO>> getSupportedJudgeTypes() {
        List<SupportedJudgeTypeVO> supportedJudgeTypes = Stream.of(JudgeValueTypeEnum.values())
                .map(type -> new SupportedJudgeTypeVO(
                        type.getValue(),
                        type.getText(),
                        type.getCategory(),
                        type.getDimensions(),
                        type.getElementType()))
                .toList();
        return ResultUtils.success(supportedJudgeTypes);
    }

    /**
     * 题库里用到的标签（不含难度标签），用得多的在前
     */
    @GetMapping("/tags")
    public BaseResponse<List<QuestionTagVO>> listQuestionTags() {
        return ResultUtils.success(questionService.listTagStats());
    }

    /**
     * 当前用户的做题进度：各难度题目总数和已通过数，以及做过的每道题的状态
     */
    @GetMapping("/progress/my")
    public BaseResponse<QuestionProgressVO> getMyQuestionProgress(HttpServletRequest request) {
        User loginUser = userService.getLoginUser(request);
        return ResultUtils.success(questionSubmitService.getMyQuestionProgress(loginUser));
    }

    /**
     * 当前用户的做题日历：最近 days 天（默认 365，7～366）每天的提交次数，以及全部提交统计
     */
    @GetMapping("/progress/calendar")
    public BaseResponse<SubmitCalendarVO> getMySubmitCalendar(
            @RequestParam(value = "days", defaultValue = "365") int days,
            HttpServletRequest request) {
        User loginUser = userService.getLoginUser(request);
        return ResultUtils.success(questionSubmitService.getMySubmitCalendar(loginUser, days));
    }

    /**
     * 当前用户的学习统计：各标签的做题情况、各语言的提交情况、最近通过的题、一次通过的题目数。
     * 按难度的进度见 /progress/my，做题日历见 /progress/calendar
     */
    @GetMapping("/progress/stats")
    public BaseResponse<LearningStatsVO> getMyLearningStats(HttpServletRequest request) {
        User loginUser = userService.getLoginUser(request);
        return ResultUtils.success(questionSubmitService.getMyLearningStats(loginUser));
    }

    /**
     * 创建
     */
    @PostMapping("/add")
    public BaseResponse<Long> addQuestion(@RequestBody QuestionAddRequest questionAddRequest, HttpServletRequest request) {
        if (questionAddRequest == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        Question question = new Question();
        BeanUtils.copyProperties(questionAddRequest, question);
        List<String> tags = questionAddRequest.getTags();
        if (tags != null) {
            question.setTags(JSONUtil.toJsonStr(tags));
        }
        JudgeCaseConfig judgeCase = questionAddRequest.getJudgeCase();
        ThrowUtils.throwIf(judgeCase == null, ErrorCode.PARAMS_ERROR, "输入参数定义不能为空");
        JudgeConfig judgeConfig = questionAddRequest.getJudgeConfig();
        if (judgeConfig != null) {
            question.setJudgeConfig(JSONUtil.toJsonStr(judgeConfig));
        }
        QuestionJudgeCaseService.SavePlan casePlan = prepareJudgeCases(question, null, judgeCase,
                questionAddRequest.getJudgeCases());
        prepareStandardSolution(question, questionAddRequest.getStandardLanguage(),
                questionAddRequest.getStandardCode());
        questionService.validQuestion(question, true);
        User loginUser = userService.getLoginUser(request);
        question.setUserId(loginUser.getId());
        // 管理员发的直接进题库，其他人的等管理员审核
        questionService.initReview(question, loginUser);
        long newQuestionId = questionService.createQuestionWithStarterCodes(question,
                questionAddRequest.getStarterCodeList(), judgeCase, casePlan);
        return ResultUtils.success(newQuestionId);
    }

    /**
     * 删除
     */
    @PostMapping("/delete")
    public BaseResponse<Boolean> deleteQuestion(@RequestBody DeleteRequest deleteRequest, HttpServletRequest request) {
        if (deleteRequest == null || deleteRequest.getId() <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        User user = userService.getLoginUser(request);
        long id = deleteRequest.getId();
        // 判断是否存在
        Question oldQuestion = questionService.getById(id);
        ThrowUtils.throwIf(oldQuestion == null, ErrorCode.NOT_FOUND_ERROR);
        // 仅本人或管理员可删除
        if (!oldQuestion.getUserId().equals(user.getId()) && !userService.isAdmin(user)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
        }
        boolean b = questionService.removeById(id);
        questionService.clearTagStats();
        // 删掉的题不再用任何图，没有别处用的图过几天被清理
        imageRefService.clearRefs(ImagePurposeEnum.QUESTION, id);
        return ResultUtils.success(b);
    }

    /**
     * 更新（仅管理员）
     */
    @PostMapping("/update")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Boolean> updateQuestion(@RequestBody QuestionUpdateRequest questionUpdateRequest) {
        if (questionUpdateRequest == null || questionUpdateRequest.getId() <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        Question question = new Question();
        BeanUtils.copyProperties(questionUpdateRequest, question);
        List<String> tags = questionUpdateRequest.getTags();
        if (tags != null) {
            question.setTags(JSONUtil.toJsonStr(tags));
        }
        JudgeConfig judgeConfig = questionUpdateRequest.getJudgeConfig();
        if (judgeConfig != null) {
            question.setJudgeConfig(JSONUtil.toJsonStr(judgeConfig));
        }
        long id = questionUpdateRequest.getId();
        // 判断是否存在
        Question oldQuestion = questionService.getById(id);
        ThrowUtils.throwIf(oldQuestion == null, ErrorCode.NOT_FOUND_ERROR);
        JudgeCaseConfig judgeCase = questionUpdateRequest.getJudgeCase();
        QuestionJudgeCaseService.SavePlan casePlan = prepareJudgeCases(question, oldQuestion, judgeCase,
                questionUpdateRequest.getJudgeCases());
        prepareStandardSolution(question, questionUpdateRequest.getStandardLanguage(),
                questionUpdateRequest.getStandardCode());
        // 参数校验
        questionService.validQuestion(question, false);
        boolean result = questionService.updateQuestionWithStarterCodes(question,
                questionUpdateRequest.getStarterCodeList(), judgeCase, casePlan);
        return ResultUtils.success(result);
    }

    /**
     * 根据 id 获取
     */
    @GetMapping("/get")
    public BaseResponse<QuestionManageVO> getQuestionById(long id, HttpServletRequest request) {
        if (id <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        Question question = questionService.getById(id);
        if (question == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR);
        }
        User loginUser = userService.getLoginUser(request);
        // 不是本人或管理员，不能直接获取所有信息
        if (!question.getUserId().equals(loginUser.getId()) && !userService.isAdmin(loginUser)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
        }
        QuestionManageVO questionManageVO = new QuestionManageVO();
        BeanUtils.copyProperties(question, questionManageVO);
        questionManageVO.setTags(JSONUtil.toList(question.getTags(), String.class));
        questionManageVO.setJudgeConfig(JSONUtil.toBean(question.getJudgeConfig(), JudgeConfig.class));
        questionManageVO.setJudgeCase(judgeCaseDataService.deserialize(question.getJudgeCase()));
        questionManageVO.setJudgeCases(questionJudgeCaseService.listSummaries(id));
        questionManageVO.setStandardLanguage(StringUtils.trimToNull(question.getStandardLanguage()));
        questionManageVO.setStandardCode(StringUtils.trimToNull(question.getStandardLanguage()) == null
                ? null : question.getStandardCode());
        return ResultUtils.success(questionManageVO);
    }

    /**
     * 根据 id 获取（脱敏）
     */
    @GetMapping("/get/vo")
    public BaseResponse<QuestionVO> getQuestionVOById(long id, HttpServletRequest request) {
        if (id <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        // 没登录也能看已通过的题；待审核、没通过的只有作者和管理员看得到
        Question question = questionService.getVisibleQuestion(id, userService.getLoginUserPermitNull(request));
        return ResultUtils.success(questionService.getQuestionVO(question, request));
    }

    /**
     * 查询题解，登录用户均可访问。
     */
    @GetMapping("/solution")
    public BaseResponse<QuestionSolutionVO> getQuestionSolution(@RequestParam long questionId,
                                                                HttpServletRequest request) {
        if (questionId <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        Question question = questionService.getVisibleQuestion(questionId, userService.getLoginUser(request));
        QuestionSolutionVO solutionVO = new QuestionSolutionVO();
        solutionVO.setQuestionId(question.getId());
        solutionVO.setAnswer(question.getAnswer());
        return ResultUtils.success(solutionVO);
    }

    /**
     * 获取题目指定语言的初始代码模板
     */
    @GetMapping("/starter-code")
    public BaseResponse<QuestionStarterCodeVO> getQuestionStarterCode(@RequestParam long questionId,
                                                                      @RequestParam String language,
                                                                      HttpServletRequest request) {
        return ResultUtils.success(questionService.getQuestionStarterCodeVO(questionId, language,
                userService.getLoginUserPermitNull(request)));
    }

    /**
     * 获取题目全部初始代码模板，用于编辑题目时回填
     */
    @GetMapping("/starter-code/list")
    public BaseResponse<List<QuestionStarterCodeVO>> listQuestionStarterCode(@RequestParam long questionId,
                                                                             HttpServletRequest request) {
        return ResultUtils.success(questionService.listQuestionStarterCodeVO(questionId,
                userService.getLoginUserPermitNull(request)));
    }

    /**
     * 分页获取列表（仅管理员）
     */
    @PostMapping("/list/page")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Page<Question>> listQuestionByPage(@RequestBody QuestionQueryRequest questionQueryRequest) {
        long current = questionQueryRequest.getCurrent();
        long size = questionQueryRequest.getPageSize();
        Page<Question> questionPage = questionService.page(new Page<>(current, size),
                questionService.getQueryWrapper(questionQueryRequest));
        return ResultUtils.success(questionPage);
    }

    /**
     * 分页获取列表（封装类）
     */
    @PostMapping("/list/page/vo")
    public BaseResponse<Page<QuestionVO>> listQuestionVOByPage(@RequestBody QuestionQueryRequest questionQueryRequest,
                                                               HttpServletRequest request) {
        long current = questionQueryRequest.getCurrent();
        long size = questionQueryRequest.getPageSize();
        // 限制爬虫
        ThrowUtils.throwIf(size > 20, ErrorCode.PARAMS_ERROR);
        // 题库只有已通过的题
        questionQueryRequest.setReviewStatus(QuestionReviewStatusEnum.APPROVED.getValue());
        QueryWrapper<Question> queryWrapper = questionService.getQueryWrapper(questionQueryRequest)
                .select(QuestionService.LIST_COLUMNS);
        if (Boolean.TRUE.equals(questionQueryRequest.getUnsolvedOnly())) {
            User loginUser = userService.getLoginUser(request);
            List<Long> solvedIds = questionSubmitService.listSolvedQuestionIds(loginUser.getId());
            queryWrapper.notIn(!solvedIds.isEmpty(), "id", solvedIds);
        }
        Page<Question> questionPage = questionService.page(new Page<>(current, size), queryWrapper);
        return ResultUtils.success(questionService.getQuestionVOPage(questionPage, request));
    }

    /**
     * 分页获取当前用户创建的资源列表
     */
    @PostMapping("/my/list/page/vo")
    public BaseResponse<Page<QuestionVO>> listMyQuestionVOByPage(@RequestBody QuestionQueryRequest questionQueryRequest,
                                                                 HttpServletRequest request) {
        if (questionQueryRequest == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        User loginUser = userService.getLoginUser(request);
        questionQueryRequest.setUserId(loginUser.getId());
        long current = questionQueryRequest.getCurrent();
        long size = questionQueryRequest.getPageSize();
        // 限制爬虫
        ThrowUtils.throwIf(size > 20, ErrorCode.PARAMS_ERROR);
        Page<Question> questionPage = questionService.page(new Page<>(current, size),
                questionService.getQueryWrapper(questionQueryRequest).select(QuestionService.LIST_COLUMNS));
        return ResultUtils.success(questionService.getQuestionVOPage(questionPage, request));
    }

    /**
     * 编辑（用户）
     */
    @PostMapping("/edit")
    public BaseResponse<Boolean> editQuestion(@RequestBody QuestionEditRequest questionEditRequest, HttpServletRequest request) {
        if (questionEditRequest == null || questionEditRequest.getId() <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        Question question = new Question();
        BeanUtils.copyProperties(questionEditRequest, question);
        List<String> tags = questionEditRequest.getTags();
        if (tags != null) {
            question.setTags(JSONUtil.toJsonStr(tags));
        }
        JudgeConfig judgeConfig = questionEditRequest.getJudgeConfig();
        if (judgeConfig != null) {
            question.setJudgeConfig(JSONUtil.toJsonStr(judgeConfig));
        }
        User loginUser = userService.getLoginUser(request);
        long id = questionEditRequest.getId();
        // 判断是否存在
        Question oldQuestion = questionService.getById(id);
        ThrowUtils.throwIf(oldQuestion == null, ErrorCode.NOT_FOUND_ERROR);
        // 仅本人或管理员可编辑
        if (!oldQuestion.getUserId().equals(loginUser.getId()) && !userService.isAdmin(loginUser)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
        }
        JudgeCaseConfig judgeCase = questionEditRequest.getJudgeCase();
        QuestionJudgeCaseService.SavePlan casePlan = prepareJudgeCases(question, oldQuestion, judgeCase,
                questionEditRequest.getJudgeCases());
        prepareStandardSolution(question, questionEditRequest.getStandardLanguage(),
                questionEditRequest.getStandardCode());
        // 参数校验
        questionService.validQuestion(question, false);
        // 作者改了要紧的内容要重新审核，没通过的改了就重新提交
        questionService.reviewAfterEdit(oldQuestion, question, questionEditRequest.getStarterCodeList(), judgeCase,
                casePlan != null && casePlan.contentChanged(), loginUser);
        boolean result = questionService.updateQuestionWithStarterCodes(question,
                questionEditRequest.getStarterCodeList(), judgeCase, casePlan);
        return ResultUtils.success(result);
    }

    /**
     * 审核（仅管理员）：通过，或者写上理由驳回
     */
    @PostMapping("/review")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Boolean> reviewQuestion(@RequestBody QuestionReviewRequest reviewRequest,
                                                HttpServletRequest request) {
        return ResultUtils.success(questionService.review(reviewRequest, userService.getLoginUser(request)));
    }

    /**
     * 等着审核的题数（仅管理员）
     */
    @GetMapping("/review/count")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Long> countPendingReview() {
        return ResultUtils.success(questionService.countPendingReview());
    }

    /**
     * 提交题目
     *
     * @param questionSubmitAddRequest 题目提交请求
     * @return 提交记录的 id
     */
    @PostMapping("/question_submit/do")
    public BaseResponse<Long> doQuestionSubmit(@RequestBody QuestionSubmitAddRequest questionSubmitAddRequest,
                                               HttpServletRequest request) {
        if (questionSubmitAddRequest == null || questionSubmitAddRequest.getQuestionId() <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        // 登录才能提交题目
        final User loginUser = userService.getLoginUser(request);
        long questionSubmitId = questionSubmitService.doQuestionSubmit(questionSubmitAddRequest, loginUser);
        return ResultUtils.success(questionSubmitId);
    }

    /**
     * 分页获取提交归档列表（全部提交视图）
     * <p>支持按判题结果（judgeResult）筛选与按提交时间/判题耗时/判题内存排序，缺省按提交时间倒序；
     * 提交代码对所有登录用户可见（产品决策：公开代码促进学习）。
     *
     * @param archiveQueryRequest 提交归档查询请求
     * @return 题目提交归档信息
     */
    @PostMapping("/question_submit/list/page")
    public BaseResponse<Page<QuestionSubmitVO>> listQuestionSubmitByPage(@RequestBody QuestionSubmitArchiveQueryRequest archiveQueryRequest,
                                                                         HttpServletRequest request) {
        // 登录才能浏览提交归档
        final User loginUser = userService.getLoginUser(request);
        return ResultUtils.success(questionSubmitService.getQuestionSubmitArchiveVOPage(archiveQueryRequest, loginUser));
    }

    /**
     * 分页获取按题目聚合的提交归档（按题目视图）
     * <p>先按判题结果筛选提交记录，再按题目聚合排序分页；total 为题目数量，
     * 每题返回筛选范围内最近一次结果、提交代码与最佳耗时/内存。
     *
     * @param groupQueryRequest 按题目聚合查询请求
     * @return 按题目聚合的提交归档分页
     */
    @PostMapping("/question_submit/group/page")
    public BaseResponse<Page<QuestionSubmitGroupVO>> listQuestionSubmitGroupByPage(@RequestBody QuestionSubmitGroupQueryRequest groupQueryRequest,
                                                                                   HttpServletRequest request) {
        // 登录才能浏览提交归档
        final User loginUser = userService.getLoginUser(request);
        return ResultUtils.success(questionSubmitService.getQuestionSubmitGroupVOPage(groupQueryRequest, loginUser));
    }

    /**
     * 分页获取当前用户在指定题目下的提交摘要
     */
    @PostMapping("/question_submit/my/list/page")
    public BaseResponse<Page<QuestionSubmitSummaryVO>> listMyQuestionSubmitByPage(
            @RequestBody QuestionSubmitQueryRequest questionSubmitQueryRequest,
            HttpServletRequest request) {
        if (questionSubmitQueryRequest == null
                || questionSubmitQueryRequest.getQuestionId() == null
                || questionSubmitQueryRequest.getQuestionId() <= 0
                || questionSubmitQueryRequest.getCurrent() <= 0
                || questionSubmitQueryRequest.getPageSize() <= 0
                || questionSubmitQueryRequest.getPageSize() > 20) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        User loginUser = userService.getLoginUser(request);
        questionSubmitQueryRequest.setUserId(loginUser.getId());
        questionSubmitQueryRequest.setSortField("createTime");
        questionSubmitQueryRequest.setSortOrder(CommonConstant.SORT_ORDER_DESC);
        Page<QuestionSubmit> questionSubmitPage = questionSubmitService.page(
                new Page<>(questionSubmitQueryRequest.getCurrent(), questionSubmitQueryRequest.getPageSize()),
                questionSubmitService.getQueryWrapper(questionSubmitQueryRequest));
        return ResultUtils.success(questionSubmitService.getQuestionSubmitSummaryVOPage(questionSubmitPage));
    }

    /**
     * 一次没通过的提交出错的那个用例的全文（判题信息里大用例只显示了开头）。登录即可，题目要看得到
     */
    @GetMapping("/question_submit/case")
    public BaseResponse<QuestionSubmitCaseVO> getQuestionSubmitCase(@RequestParam long id,
                                                                  HttpServletRequest request) {
        ThrowUtils.throwIf(id <= 0, ErrorCode.PARAMS_ERROR);
        User loginUser = userService.getLoginUser(request);
        // 一个用例最大 8MB 输入，读出来、转成响应要占几十 MB：每人每分钟有上限，全站同时只取两个
        ThrowUtils.throwIf(!attemptCounter.tryAcquire("submit-case:" + loginUser.getId(), CASE_DOWNLOADS_PER_MINUTE,
                Duration.ofMinutes(1)), ErrorCode.SUBMIT_RATE_LIMITED, "取得太频繁，歇一会儿再取");
        ThrowUtils.throwIf(!caseDownloads.tryAcquire(), ErrorCode.SUBMIT_RATE_LIMITED, "取用例的人太多，稍后再试");
        try {
            QuestionSubmit questionSubmit = questionSubmitService.getById(id);
            ThrowUtils.throwIf(questionSubmit == null, ErrorCode.NOT_FOUND_ERROR);
            questionService.getVisibleQuestion(questionSubmit.getQuestionId(), loginUser);
            JudgeInfo judgeInfo = StringUtils.isBlank(questionSubmit.getJudgeInfo())
                    ? null : JSONUtil.toBean(questionSubmit.getJudgeInfo(), JudgeInfo.class);
            return ResultUtils.success(questionJudgeCaseService.getSubmissionCase(questionSubmit.getQuestionId(),
                    judgeInfo));
        } finally {
            caseDownloads.release();
        }
    }

    /**
     * 获取当前用户的某次提交详情
     */
    @GetMapping("/question_submit/my/get")
    public BaseResponse<QuestionSubmitVO> getMyQuestionSubmitById(@RequestParam long id,
                                                                  HttpServletRequest request) {
        if (id <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        User loginUser = userService.getLoginUser(request);
        QuestionSubmit questionSubmit = questionSubmitService.getByIdAndUserId(id, loginUser.getId());
        if (questionSubmit == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR);
        }
        QuestionSubmitVO vo = questionSubmitService.getQuestionSubmitVO(questionSubmit, loginUser);
        Integer status = questionSubmit.getStatus();
        if (status != null && !QuestionSubmitStatusEnum.WAITING.getValue().equals(status)
                && !QuestionSubmitStatusEnum.RUNNING.getValue().equals(status)) {
            // 判完了带上题目最新的提交数和通过数（和状态在同一个事务里更新），按主键只取这两列
            Question question = questionService.getOne(new QueryWrapper<Question>()
                    .select("id", "submitNum", "acceptedNum")
                    .eq("id", questionSubmit.getQuestionId()));
            if (question != null) {
                vo.setQuestionSubmitNum(question.getSubmitNum());
                vo.setQuestionAcceptedNum(question.getAcceptedNum());
            }
        }
        return ResultUtils.success(vo);
    }

    /**
     * 根据题目提交 id 获取详情（登录即可查看任意提交，提交代码对所有登录用户可见）
     */
    @GetMapping("/question_submit/get")
    public BaseResponse<QuestionSubmit> getQuestionSubmitById(long id, HttpServletRequest request) {
        if (id <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        QuestionSubmit questionSubmit = questionSubmitService.getById(id);
        if (questionSubmit == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR);
        }
        // 登录即可查看（产品决策：公开代码促进学习），仅需校验登录态
        userService.getLoginUser(request);
        return ResultUtils.success(questionSubmit);
    }

    /**
     * 获取提交的指标排名数据（同题同语言对比）
     * <p>对比人群：同一道题、同语言、通过（Accepted）且指标有效的提交（含本人若已通过）；
     * 耗时/内存越小越好，返回人群总数与指标大于等于本次提交（含本人与持平）的数量，比例由前端计算展示。
     * 首次通过提交为 1/1（即超过 100%），只要本人有指标就必有数据。
     *
     * @param id 提交 id
     * @return 排名统计数据（本人无有效指标时对应计数字段为 null）
     */
    @GetMapping("/question_submit/rank")
    public BaseResponse<QuestionSubmitRankVO> getQuestionSubmitRank(@RequestParam long id, HttpServletRequest request) {
        if (id <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        // 登录即可查看
        userService.getLoginUser(request);
        return ResultUtils.success(questionSubmitService.getQuestionSubmitRank(id));
    }

    /**
     * 获取提交的排队状态（判题削峰：排队人数展示）
     * <p>待判题时返回前方排队人数与队列总长，队列按提交顺序派发，人数与实际判题顺序一致；
     * 非待判题状态前方人数为 0，前端收到 2/3 状态可停止轮询。
     *
     * @param id 提交 id
     * @return 排队状态
     */
    @GetMapping("/question_submit/queue/status")
    public BaseResponse<QuestionSubmitQueueStatusVO> getQuestionSubmitQueueStatus(@RequestParam long id,
                                                                                  HttpServletRequest request) {
        if (id <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        // 登录即可查看（与提交浏览一致）
        userService.getLoginUser(request);
        return ResultUtils.success(questionSubmitService.getQuestionSubmitQueueStatus(id));
    }

    /**
     * 把参数定义放进 question，检查要保存的用例，算出用例要怎么增删改。
     *
     * @param old 已有题目；新建时为 null
     * @return 用例的保存计划；没传用例（只改别的）时为 null
     */
    private QuestionJudgeCaseService.SavePlan prepareJudgeCases(Question question, Question old,
                                                                JudgeCaseConfig judgeCase,
                                                                List<QuestionJudgeCaseSaveRequest> judgeCases) {
        boolean definitionsChanged = false;
        if (judgeCase != null) {
            question.setJudgeCase(judgeCaseDataService.validateAndSerialize(judgeCase));
            definitionsChanged = old == null || !judgeCase.equals(judgeCaseDataService.deserialize(old.getJudgeCase()));
        }
        if (judgeCases == null) {
            // 新题目必须有用例；改了参数定义，旧用例可能不再合法，要一起提交
            ThrowUtils.throwIf(old == null || definitionsChanged, ErrorCode.PARAMS_ERROR, "判题用例不能为空");
            return null;
        }
        JudgeCaseConfig config = judgeCase != null ? judgeCase : judgeCaseDataService.deserialize(old.getJudgeCase());
        return questionJudgeCaseService.plan(old == null ? null : old.getId(), config, definitionsChanged, judgeCases);
    }

    /**
     * 检查标程放进 question。language 为 null 表示不改；为空串表示去掉标程
     */
    private void prepareStandardSolution(Question question, String language, String code) {
        question.setStandardLanguage(null);
        question.setStandardCode(null);
        if (language == null) {
            return;
        }
        if (StringUtils.isBlank(language)) {
            question.setStandardLanguage("");
            question.setStandardCode("");
            return;
        }
        ThrowUtils.throwIf(QuestionSubmitLanguageEnum.getEnumByValue(language) == null,
                ErrorCode.PARAMS_ERROR, "标程的语言不对");
        ThrowUtils.throwIf(StringUtils.isBlank(code), ErrorCode.PARAMS_ERROR, "标程代码是空的");
        ThrowUtils.throwIf(code.length() > MAX_STANDARD_CODE_CHARS, ErrorCode.PARAMS_ERROR, "标程代码太长");
        question.setStandardLanguage(language);
        question.setStandardCode(code);
    }
}
