package com.hjl.oj.controller;

import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.DeleteRequest;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.common.ResultUtils;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.model.dto.chat.ChatConversationUpdateRequest;
import com.hjl.oj.model.dto.chat.ChatOpenRequest;
import com.hjl.oj.model.dto.chat.ChatReactRequest;
import com.hjl.oj.model.dto.chat.ChatReadRequest;
import com.hjl.oj.model.dto.chat.ChatRecallRequest;
import com.hjl.oj.model.dto.chat.ChatSendRequest;
import com.hjl.oj.model.vo.ChatMessageVO;
import com.hjl.oj.model.vo.ChatReactionVO;
import com.hjl.oj.model.vo.ChatUnreadVO;
import com.hjl.oj.model.vo.ConversationVO;
import com.hjl.oj.service.ChatService;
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
 * 一对一聊天（都要登录）。新消息经 /realtime/stream 推送，规则见 AGENTS.md「好友和聊天」，前端对接见 docs/frontend/chat.md
 */
@RestController
@RequestMapping("/chat")
public class ChatController {

    @Resource
    private ChatService chatService;

    @Resource
    private UserService userService;

    @Operation(summary = "我的会话：置顶的在前，其余按最后一条消息的时间")
    @GetMapping("/conversation/list")
    public BaseResponse<List<ConversationVO>> listChatConversations(HttpServletRequest request) {
        return ResultUtils.success(chatService.listConversations(userService.getLoginUser(request)));
    }

    @Operation(summary = "一个会话")
    @GetMapping("/conversation/get")
    public BaseResponse<ConversationVO> getChatConversation(@RequestParam long id, HttpServletRequest request) {
        return ResultUtils.success(chatService.getConversation(id, userService.getLoginUser(request)));
    }

    @Operation(summary = "打开和某个人的会话（没有就建一个，对方在我发消息前看不到）")
    @PostMapping("/conversation/open")
    public BaseResponse<ConversationVO> openChatConversation(@RequestBody ChatOpenRequest openRequest,
                                                         HttpServletRequest request) {
        ThrowUtils.throwIf(openRequest == null || openRequest.getUserId() == null, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(chatService.openConversation(openRequest.getUserId(),
                userService.getLoginUser(request)));
    }

    @Operation(summary = "置顶、免打扰")
    @PostMapping("/conversation/update")
    public BaseResponse<Boolean> updateChatConversation(@RequestBody ChatConversationUpdateRequest updateRequest,
                                                    HttpServletRequest request) {
        return ResultUtils.success(chatService.updateConversation(updateRequest, userService.getLoginUser(request)));
    }

    @Operation(summary = "删除会话（只删我这边）")
    @PostMapping("/conversation/delete")
    public BaseResponse<Boolean> deleteChatConversation(@RequestBody DeleteRequest deleteRequest,
                                                    HttpServletRequest request) {
        ThrowUtils.throwIf(deleteRequest == null || deleteRequest.getId() == null, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(chatService.deleteConversation(deleteRequest.getId(),
                userService.getLoginUser(request)));
    }

    @Operation(summary = "消息：afterId 取它之后的（补拉），否则取 beforeId 之前的（往上翻），都按时间正序")
    @GetMapping("/message/list")
    public BaseResponse<List<ChatMessageVO>> listChatMessages(@RequestParam long conversationId,
                                                              @RequestParam(required = false) Long beforeId,
                                                              @RequestParam(required = false) Long afterId,
                                                              @RequestParam(required = false) Integer limit,
                                                              HttpServletRequest request) {
        return ResultUtils.success(chatService.listMessages(conversationId, beforeId, afterId, limit,
                userService.getLoginUser(request)));
    }

    @Operation(summary = "分享过的：会话里没撤回的卡片，新的在前；type 为空是全部，beforeId 往前翻")
    @GetMapping("/shared")
    public BaseResponse<List<ChatMessageVO>> listChatShared(@RequestParam long conversationId,
                                                            @RequestParam(required = false) String type,
                                                            @RequestParam(required = false) Long beforeId,
                                                            @RequestParam(required = false) Integer limit,
                                                            HttpServletRequest request) {
        return ResultUtils.success(chatService.listShared(conversationId, type, beforeId, limit,
                userService.getLoginUser(request)));
    }

    @Operation(summary = "发消息：文字，或者 OJ 表情（sticker）")
    @PostMapping("/message/send")
    public BaseResponse<ChatMessageVO> sendChatMessage(@RequestBody ChatSendRequest sendRequest,
                                                       HttpServletRequest request) {
        return ResultUtils.success(chatService.sendMessage(sendRequest, userService.getLoginUser(request)));
    }

    @Operation(summary = "撤回自己的消息（发出后 2 分钟内）")
    @PostMapping("/message/recall")
    public BaseResponse<Boolean> recallChatMessage(@RequestBody ChatRecallRequest recallRequest,
                                                   HttpServletRequest request) {
        ThrowUtils.throwIf(recallRequest == null || recallRequest.getMessageId() == null, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(chatService.recallMessage(recallRequest.getMessageId(),
                userService.getLoginUser(request)));
    }

    @Operation(summary = "表情回应：每人对一条消息只留一个，换一个就替换，emoji 为空是取消；返回这条消息现在全部的回应")
    @PostMapping("/message/react")
    public BaseResponse<List<ChatReactionVO>> reactChatMessage(@RequestBody ChatReactRequest reactRequest,
                                                               HttpServletRequest request) {
        ThrowUtils.throwIf(reactRequest == null || reactRequest.getMessageId() == null, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(chatService.react(reactRequest.getMessageId(), reactRequest.getEmoji(),
                userService.getLoginUser(request)));
    }

    @Operation(summary = "读到了某条消息")
    @PostMapping("/read")
    public BaseResponse<Boolean> markChatRead(@RequestBody ChatReadRequest readRequest, HttpServletRequest request) {
        ThrowUtils.throwIf(readRequest == null || readRequest.getConversationId() == null
                || readRequest.getMessageId() == null, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(chatService.markRead(readRequest.getConversationId(), readRequest.getMessageId(),
                userService.getLoginUser(request)));
    }

    @Operation(summary = "侧栏红点：未读条数、小圆点、陌生人消息、好友申请")
    @GetMapping("/unread")
    public BaseResponse<ChatUnreadVO> getChatUnread(HttpServletRequest request) {
        return ResultUtils.success(chatService.getUnread(userService.getLoginUser(request)));
    }
}
