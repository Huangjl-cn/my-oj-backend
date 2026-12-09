package com.hjl.oj.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hjl.oj.model.dto.feedback.QuestionFeedbackAddRequest;
import com.hjl.oj.model.dto.feedback.QuestionFeedbackHandleRequest;
import com.hjl.oj.model.dto.feedback.QuestionFeedbackQueryRequest;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.QuestionFeedbackVO;

import java.util.List;

/**
 * 题目反馈和管理员处理。规则见 AGENTS.md「题目反馈」
 */
public interface QuestionFeedbackService {

    /**
     * 反馈一道能看到的题；截图只能是自己传的反馈截图
     *
     * @return 反馈 id
     */
    long add(QuestionFeedbackAddRequest request, User loginUser);

    /**
     * 我对这道题的反馈，新的在前
     */
    List<QuestionFeedbackVO> listMine(long questionId, User loginUser);

    Page<QuestionFeedbackVO> listFeedback(QuestionFeedbackQueryRequest request);

    boolean handle(QuestionFeedbackHandleRequest request, User admin);

    long countPending();

    /**
     * 这条反馈是不是这个人的（看截图时用：只认反馈人自己的反馈）
     */
    boolean isOwnedBy(long feedbackId, long userId);
}
