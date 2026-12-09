package com.hjl.oj.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hjl.oj.annotation.AuthCheck;
import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.common.ResultUtils;
import com.hjl.oj.constant.UserConstant;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.model.dto.feedback.QuestionFeedbackAddRequest;
import com.hjl.oj.model.dto.feedback.QuestionFeedbackHandleRequest;
import com.hjl.oj.model.dto.feedback.QuestionFeedbackQueryRequest;
import com.hjl.oj.model.vo.QuestionFeedbackVO;
import com.hjl.oj.service.QuestionFeedbackService;
import com.hjl.oj.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 题目反馈（登录用户）和处理（管理员）。规则见 AGENTS.md「题目反馈」
 */
@RestController
@RequestMapping("/question/feedback")
public class QuestionFeedbackController {

    @Resource
    private QuestionFeedbackService questionFeedbackService;

    @Resource
    private UserService userService;

    @Operation(summary = "反馈一道题的问题：类型、说明、最多 3 张截图")
    @PostMapping("/add")
    public BaseResponse<Long> addQuestionFeedback(@RequestBody QuestionFeedbackAddRequest addRequest,
                                                  HttpServletRequest request) {
        return ResultUtils.success(questionFeedbackService.add(addRequest, userService.getLoginUser(request)));
    }

    @Operation(summary = "我对这道题的反馈和处理结果，新的在前")
    @GetMapping("/my")
    public BaseResponse<List<QuestionFeedbackVO>> listMyQuestionFeedback(@RequestParam long questionId,
                                                                        HttpServletRequest request) {
        return ResultUtils.success(questionFeedbackService.listMine(questionId, userService.getLoginUser(request)));
    }

    @Operation(summary = "题目反馈列表（管理员）：按状态，待处理的先来的在前")
    @PostMapping("/admin/list")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Page<QuestionFeedbackVO>> listQuestionFeedback(
            @RequestBody QuestionFeedbackQueryRequest queryRequest) {
        return ResultUtils.success(questionFeedbackService.listFeedback(queryRequest));
    }

    @Operation(summary = "处理题目反馈（管理员）：已修复或不用改，可以回一句")
    @PostMapping("/admin/handle")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Boolean> handleQuestionFeedback(@RequestBody QuestionFeedbackHandleRequest handleRequest,
                                                        HttpServletRequest request) {
        ThrowUtils.throwIf(handleRequest == null || handleRequest.getId() == null, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(questionFeedbackService.handle(handleRequest, userService.getLoginUser(request)));
    }

    @Operation(summary = "待处理的题目反馈数（管理员）")
    @GetMapping("/admin/count")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Long> countPendingQuestionFeedback() {
        return ResultUtils.success(questionFeedbackService.countPending());
    }
}
