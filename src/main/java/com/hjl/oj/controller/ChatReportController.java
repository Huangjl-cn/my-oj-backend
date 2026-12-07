package com.hjl.oj.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hjl.oj.annotation.AuthCheck;
import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.common.ResultUtils;
import com.hjl.oj.constant.UserConstant;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.model.dto.report.ChatReportHandleRequest;
import com.hjl.oj.model.dto.report.ChatReportQueryRequest;
import com.hjl.oj.model.dto.report.ChatReportRequest;
import com.hjl.oj.model.vo.ChatReportVO;
import com.hjl.oj.service.ChatReportService;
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

/**
 * 举报（登录用户）和处理（管理员）。规则见 AGENTS.md「举报」
 */
@RestController
@RequestMapping("/chat")
public class ChatReportController {

    @Resource
    private ChatReportService chatReportService;

    @Resource
    private UserService userService;

    @Operation(summary = "举报一条消息（messageId）或一个人的资料（userId）")
    @PostMapping("/report")
    public BaseResponse<Boolean> reportChat(@RequestBody ChatReportRequest reportRequest, HttpServletRequest request) {
        return ResultUtils.success(chatReportService.report(reportRequest, userService.getLoginUser(request)));
    }

    @Operation(summary = "举报列表（管理员）：按状态，待处理的先来的在前")
    @PostMapping("/admin/report/list")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Page<ChatReportVO>> listChatReports(@RequestBody ChatReportQueryRequest queryRequest) {
        return ResultUtils.success(chatReportService.listReports(queryRequest));
    }

    @Operation(summary = "一条举报（管理员）：带被举报的消息前后几条和被举报人的近况")
    @GetMapping("/admin/report/get")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<ChatReportVO> getChatReport(@RequestParam long id) {
        return ResultUtils.success(chatReportService.getReport(id));
    }

    @Operation(summary = "处理举报（管理员）：驳回，或删消息、清空资料，加上禁止私信、封号")
    @PostMapping("/admin/report/handle")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Boolean> handleChatReport(@RequestBody ChatReportHandleRequest handleRequest,
                                                  HttpServletRequest request) {
        ThrowUtils.throwIf(handleRequest == null || handleRequest.getId() == null, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(chatReportService.handle(handleRequest, userService.getLoginUser(request)));
    }

    @Operation(summary = "待处理的举报数（管理员）")
    @GetMapping("/admin/report/count")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Long> countPendingChatReports() {
        return ResultUtils.success(chatReportService.countPending());
    }
}
