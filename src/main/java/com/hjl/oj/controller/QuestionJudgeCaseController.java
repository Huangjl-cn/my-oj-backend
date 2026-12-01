package com.hjl.oj.controller;

import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.common.ResultUtils;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.judge.StandardRunService;
import com.hjl.oj.model.dto.question.StandardRunRequest;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.entity.QuestionJudgeCase;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.QuestionJudgeCaseVO;
import com.hjl.oj.model.vo.StandardRunVO;
import com.hjl.oj.service.QuestionJudgeCaseService;
import com.hjl.oj.service.QuestionService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/**
 * 判题用例：出题页取大用例的全文、用标程生成或核对预期输出。只有题目作者和管理员能用
 */
@RestController
@RequestMapping("/question/judge-case")
public class QuestionJudgeCaseController {

    @Resource
    private QuestionJudgeCaseService questionJudgeCaseService;

    @Resource
    private QuestionService questionService;

    @Resource
    private UserService userService;

    @Resource
    private StandardRunService standardRunService;

    /**
     * 一个用例的全文（编辑页列表里大用例只给了开头）
     */
    @GetMapping("/get")
    public BaseResponse<QuestionJudgeCaseVO> getJudgeCase(@RequestParam long id, HttpServletRequest request) {
        QuestionJudgeCase judgeCase = questionJudgeCaseService.getById(id);
        ThrowUtils.throwIf(judgeCase == null, ErrorCode.NOT_FOUND_ERROR, "用例不存在");
        User user = userService.getLoginUser(request);
        Question question = questionService.getById(judgeCase.getQuestionId());
        ThrowUtils.throwIf(question == null, ErrorCode.NOT_FOUND_ERROR, "题目不存在");
        ThrowUtils.throwIf(!question.getUserId().equals(user.getId()) && !userService.isAdmin(user),
                ErrorCode.NO_AUTH_ERROR);
        QuestionJudgeCaseVO vo = new QuestionJudgeCaseVO();
        vo.setId(judgeCase.getId());
        vo.setInput(judgeCase.getInput());
        vo.setInputBytes((long) judgeCase.getInput().getBytes(StandardCharsets.UTF_8).length);
        vo.setExpectedOutput(judgeCase.getExpectedOutput());
        vo.setOutputBytes((long) judgeCase.getExpectedOutput().getBytes(StandardCharsets.UTF_8).length);
        vo.setInputSource(judgeCase.getInputSource());
        vo.setOutputSource(judgeCase.getOutputSource());
        vo.setVerified(judgeCase.getVerified() != null && judgeCase.getVerified() == 1);
        return ResultUtils.success(vo);
    }

    /**
     * 用标程跑用例（后台任务），返回任务 id
     */
    @PostMapping("/standard-run")
    public BaseResponse<String> startStandardRun(@RequestBody StandardRunRequest runRequest,
                                                 HttpServletRequest request) {
        return ResultUtils.success(standardRunService.start(runRequest, userService.getLoginUser(request)));
    }

    /**
     * 标程任务的进度；from 是页面已经拿到的结果个数
     */
    @GetMapping("/standard-run/get")
    public BaseResponse<StandardRunVO> getStandardRun(@RequestParam String taskId,
                                                      @RequestParam(defaultValue = "0") int from,
                                                      HttpServletRequest request) {
        return ResultUtils.success(standardRunService.get(taskId, from, userService.getLoginUser(request)));
    }
}
