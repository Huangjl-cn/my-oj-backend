package com.hjl.oj.controller;

import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.ResultUtils;
import com.hjl.oj.model.dto.share.ShareRevokeRequest;
import com.hjl.oj.model.dto.share.ShareSendRequest;
import com.hjl.oj.model.vo.ShareRecipientVO;
import com.hjl.oj.model.vo.ShareResultVO;
import com.hjl.oj.service.ShareService;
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
 * 分享（都要登录）：题目、题解、提交、笔记、题单、战绩发到聊天里。规则见 AGENTS.md「分享」，前端对接见 docs/frontend/chat.md
 */
@RestController
@RequestMapping("/share")
public class ShareController {

    @Resource
    private ShareService shareService;

    @Resource
    private UserService userService;

    @Operation(summary = "分享给几个人（最多 20 个）：每人的会话里一张卡片，笔记和自己的题单同时开只读；逐个返回结果")
    @PostMapping("/send")
    public BaseResponse<List<ShareResultVO>> sendShare(@RequestBody ShareSendRequest sendRequest,
                                                       HttpServletRequest request) {
        return ResultUtils.success(shareService.send(sendRequest, userService.getLoginUser(request)));
    }

    @Operation(summary = "收回笔记、题单的分享：对方不能再看")
    @PostMapping("/revoke")
    public BaseResponse<Boolean> revokeShare(@RequestBody ShareRevokeRequest revokeRequest,
                                             HttpServletRequest request) {
        return ResultUtils.success(shareService.revoke(revokeRequest, userService.getLoginUser(request)));
    }

    @Operation(summary = "这篇笔记 / 这个题单分享给了谁")
    @GetMapping("/list")
    public BaseResponse<List<ShareRecipientVO>> listShareRecipients(@RequestParam String type, @RequestParam long id,
                                                                    HttpServletRequest request) {
        return ResultUtils.success(shareService.listRecipients(type, id, userService.getLoginUser(request)));
    }
}
