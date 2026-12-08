package com.hjl.oj.controller;

import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.common.ResultUtils;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.model.dto.friend.FriendRemarkRequest;
import com.hjl.oj.model.dto.friend.FriendRequestHandleRequest;
import com.hjl.oj.model.dto.friend.FriendTargetRequest;
import com.hjl.oj.model.vo.ChatUserVO;
import com.hjl.oj.model.vo.FriendPresenceVO;
import com.hjl.oj.model.vo.FriendRequestVO;
import com.hjl.oj.model.vo.FriendVO;
import com.hjl.oj.model.vo.UserCardVO;
import com.hjl.oj.service.FriendService;
import com.hjl.oj.service.PresenceService;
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
 * 好友（都要登录）。规则见 AGENTS.md「好友和聊天」，前端对接见 docs/frontend/chat.md
 */
@RestController
@RequestMapping("/friend")
public class FriendController {

    @Resource
    private FriendService friendService;

    @Resource
    private PresenceService presenceService;

    @Resource
    private UserService userService;

    @Operation(summary = "申请加好友；返回 sent（等对方处理）或 friends（对方也申请过我，直接成为好友）")
    @PostMapping("/request/send")
    public BaseResponse<String> sendFriendRequest(@RequestBody FriendTargetRequest targetRequest,
                                                  HttpServletRequest request) {
        return ResultUtils.success(friendService.sendRequest(targetId(targetRequest),
                userService.getLoginUser(request)));
    }

    @Operation(summary = "别人发给我的、待处理的好友申请")
    @GetMapping("/request/list")
    public BaseResponse<List<FriendRequestVO>> listFriendRequests(HttpServletRequest request) {
        return ResultUtils.success(friendService.listRequests(userService.getLoginUser(request)));
    }

    @Operation(summary = "通过或忽略一条好友申请（忽略不通知对方）")
    @PostMapping("/request/handle")
    public BaseResponse<Boolean> handleFriendRequest(@RequestBody FriendRequestHandleRequest handleRequest,
                                                     HttpServletRequest request) {
        ThrowUtils.throwIf(handleRequest == null || handleRequest.getRequestId() == null
                || handleRequest.getAccept() == null, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(friendService.handleRequest(handleRequest.getRequestId(),
                handleRequest.getAccept(), userService.getLoginUser(request)));
    }

    @Operation(summary = "我的好友，按名字排")
    @GetMapping("/list")
    public BaseResponse<List<FriendVO>> listFriends(HttpServletRequest request) {
        return ResultUtils.success(friendService.listFriends(userService.getLoginUser(request)));
    }

    @Operation(summary = "好友的在线状态（我关了在线状态时为空）；之后的变化走推送的 presence 事件")
    @GetMapping("/presence")
    public BaseResponse<List<FriendPresenceVO>> listFriendPresence(HttpServletRequest request) {
        return ResultUtils.success(presenceService.listFriends(userService.getLoginUser(request)));
    }

    @Operation(summary = "改好友备注；空就去掉")
    @PostMapping("/remark")
    public BaseResponse<Boolean> setFriendRemark(@RequestBody FriendRemarkRequest remarkRequest,
                                                 HttpServletRequest request) {
        ThrowUtils.throwIf(remarkRequest == null || remarkRequest.getUserId() == null, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(friendService.setRemark(remarkRequest.getUserId(), remarkRequest.getRemark(),
                userService.getLoginUser(request)));
    }

    @Operation(summary = "删好友（两边都解除，不通知对方）")
    @PostMapping("/delete")
    public BaseResponse<Boolean> deleteFriend(@RequestBody FriendTargetRequest targetRequest,
                                              HttpServletRequest request) {
        return ResultUtils.success(friendService.deleteFriend(targetId(targetRequest),
                userService.getLoginUser(request)));
    }

    @Operation(summary = "拉黑（同时删好友，不通知对方）")
    @PostMapping("/block")
    public BaseResponse<Boolean> blockUser(@RequestBody FriendTargetRequest targetRequest,
                                           HttpServletRequest request) {
        return ResultUtils.success(friendService.block(targetId(targetRequest), userService.getLoginUser(request)));
    }

    @Operation(summary = "移出黑名单")
    @PostMapping("/unblock")
    public BaseResponse<Boolean> unblockUser(@RequestBody FriendTargetRequest targetRequest,
                                             HttpServletRequest request) {
        return ResultUtils.success(friendService.unblock(targetId(targetRequest), userService.getLoginUser(request)));
    }

    @Operation(summary = "我的黑名单")
    @GetMapping("/block/list")
    public BaseResponse<List<ChatUserVO>> listBlockedUsers(HttpServletRequest request) {
        return ResultUtils.success(friendService.listBlocked(userService.getLoginUser(request)));
    }

    @Operation(summary = "按完整账号找人；没找到 data 为空")
    @GetMapping("/search")
    public BaseResponse<UserCardVO> searchUserByAccount(@RequestParam String account, HttpServletRequest request) {
        return ResultUtils.success(friendService.findByAccount(account, userService.getLoginUser(request)));
    }

    private static long targetId(FriendTargetRequest targetRequest) {
        ThrowUtils.throwIf(targetRequest == null || targetRequest.getUserId() == null
                || targetRequest.getUserId() <= 0, ErrorCode.PARAMS_ERROR);
        return targetRequest.getUserId();
    }
}
