package com.hjl.oj.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.IService;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.QuestionQueryRequest;
import com.hjl.oj.model.dto.question.QuestionReviewRequest;
import com.hjl.oj.model.dto.question.QuestionStarterCodeSaveRequest;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.QuestionStarterCodeVO;
import com.hjl.oj.model.vo.QuestionTagVO;
import com.hjl.oj.model.vo.QuestionVO;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

/**
 * @author hjl15
 * @description 针对表【question(题目)】的数据库操作Service
 * @createDate 2025-12-18 13:42:50
 */
public interface QuestionService extends IService<Question> {
    /**
     * 校验
     */
    void validQuestion(Question question, boolean add);

    /**
     * 创建题目及其初始代码模板、判题用例。
     */
    long createQuestionWithStarterCodes(Question question,
                                        List<QuestionStarterCodeSaveRequest> starterCodeList,
                                        JudgeCaseConfig judgeCaseConfig,
                                        QuestionJudgeCaseService.SavePlan casePlan);

    /**
     * 更新题目及其初始代码模板、判题用例。casePlan 为 null 表示不改用例
     */
    boolean updateQuestionWithStarterCodes(Question question,
                                           List<QuestionStarterCodeSaveRequest> starterCodeList,
                                           JudgeCaseConfig judgeCaseConfig,
                                           QuestionJudgeCaseService.SavePlan casePlan);

    /**
     * 原子更新题目的提交数和通过数。
     *
     * @param questionId 题目 id
     * @param accepted   本次提交是否通过
     */
    boolean incrementJudgeCount(long questionId, boolean accepted);

    /**
     * 获取题目指定语言的初始代码模板（题目要对 user 可见）。
     */
    QuestionStarterCodeVO getQuestionStarterCodeVO(long questionId, String language, User user);

    /**
     * 获取题目全部初始代码模板（题目要对 user 可见）。
     */
    List<QuestionStarterCodeVO> listQuestionStarterCodeVO(long questionId, User user);

    // region 审核

    /**
     * 这道题对这个用户可见吗：已通过的所有人可见，待审核和没通过的只有作者和管理员可见。
     *
     * @param user 当前用户，没登录时为 null
     */
    boolean isVisibleTo(Question question, User user);

    /**
     * 只取 isVisibleTo 要的列（id、作者、审核状态），判断能不能看题目里的图用，不读题面、题解、标程；不存在为 null
     */
    Question getForVisibility(long questionId);

    /**
     * 取一道这个用户能看到的题；不存在、已删除、看不到的都当作不存在（NOT_FOUND「题目不存在」）
     *
     * @param user 当前用户，没登录时为 null
     */
    Question getVisibleQuestion(long questionId, User user);

    /**
     * 发题时定审核状态：管理员发的直接通过，其他人发的待审核
     */
    void initReview(Question question, User creator);

    /**
     * 作者改题时定审核状态（写进 update，管理员改不影响）：
     * 已通过的题改了题面、答案、判题配置、用例或初始代码要重新审核（只改标签、标程不用）；待审核、没通过的题改了就（重新）提交审核。
     *
     * @param old          改之前的题
     * @param update       要写进去的改动，题目字段为 null 表示不改
     * @param casesChanged 用例的内容、个数或顺序有没有变
     * @return 改完是不是待审核
     */
    boolean reviewAfterEdit(Question old, Question update, List<QuestionStarterCodeSaveRequest> starterCodeList,
                            JudgeCaseConfig judgeCaseConfig, boolean casesChanged, User editor);

    /**
     * 管理员审核：通过，或者写上理由驳回（已通过的也可以驳回，相当于下架）
     */
    boolean review(QuestionReviewRequest request, User admin);

    /**
     * 等着审核的题数
     */
    long countPendingReview();

    // endregion

    /**
     * 获取查询条件
     */
    QueryWrapper<Question> getQueryWrapper(QuestionQueryRequest questionQueryRequest);

    /**
     * 列表要的列：不读题面、题解、用例定义、标程（一行能有几十 KB，列表页一次 20 行）
     */
    String[] LIST_COLUMNS = {"id", "userId", "title", "tags", "submitNum", "acceptedNum", "reviewStatus",
            "reviewMessage", "createTime", "updateTime"};

    /**
     * 题库里用到的标签和各自的题目数，不含难度标签，用得多的在前。存在内存里，题目增删改、审核时清掉
     */
    List<QuestionTagVO> listTagStats();

    /**
     * 题库变了（加题、改题、删题、审核）：标签统计下次重算。在事务里调用时提交后再清一次
     */
    void clearTagStats();

    /**
     * 获取题目封装
     */
    QuestionVO getQuestionVO(Question question, HttpServletRequest request);

    /**
     * 分页获取题目封装
     */
    Page<QuestionVO> getQuestionVOPage(Page<Question> questionPage, HttpServletRequest request);

}
