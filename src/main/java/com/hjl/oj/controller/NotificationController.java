package com.hjl.oj.controller;

import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.common.ResultUtils;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.model.dto.notification.NotificationDoneRequest;
import com.hjl.oj.model.vo.NotificationListVO;
import com.hjl.oj.service.NotificationService;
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
 * 通知：举报、题目反馈、题目审核的结果。规则见 AGENTS.md「通知」
 */
@RestController
@RequestMapping("/notification")
public class NotificationController {

    @Resource
    private NotificationService notificationService;

    @Resource
    private UserService userService;

    @Operation(summary = "我的通知：新的在前，beforeId 往前翻；带未读数和是不是标为完成了")
    @GetMapping("/list")
    public BaseResponse<NotificationListVO> listNotifications(@RequestParam(required = false) Long beforeId,
                                                             @RequestParam(required = false) Integer limit,
                                                             HttpServletRequest request) {
        return ResultUtils.success(notificationService.list(beforeId, limit, userService.getLoginUser(request)));
    }

    @Operation(summary = "全部标为已读")
    @PostMapping("/read")
    public BaseResponse<Boolean> markNotificationsRead(HttpServletRequest request) {
        return ResultUtils.success(notificationService.markRead(userService.getLoginUser(request)));
    }

    @Operation(summary = "「通知」标为完成（从消息列表收起来，同时全部已读），或者移回列表")
    @PostMapping("/done")
    public BaseResponse<Boolean> setNotificationsDone(@RequestBody NotificationDoneRequest doneRequest,
                                                      HttpServletRequest request) {
        ThrowUtils.throwIf(doneRequest == null || doneRequest.getDone() == null, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(notificationService.setDone(doneRequest.getDone(),
                userService.getLoginUser(request)));
    }
}
