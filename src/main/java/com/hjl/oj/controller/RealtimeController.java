package com.hjl.oj.controller;

import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.realtime.RealtimeHub;
import com.hjl.oj.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 实时推送通道：浏览器用 EventSource 连着，收新消息、好友申请等事件（见 RealtimeEvents）
 */
@RestController
@RequestMapping("/realtime")
public class RealtimeController {

    @Resource
    private RealtimeHub realtimeHub;

    @Resource
    private UserService userService;

    @Operation(summary = "推送通道（SSE，GET）；没登录时发一个 denied 就结束")
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(HttpServletRequest request, HttpServletResponse response,
                             @RequestHeader(value = "Last-Event-ID", required = false) String lastEventHeader,
                             @RequestParam(value = "lastEventId", required = false) String lastEventParam) {
        User loginUser;
        try {
            loginUser = userService.getLoginUser(request);
        } catch (BusinessException e) {
            // EventSource 只认 text/event-stream：报错也用事件说，页面收到后不再重连
            return realtimeHub.denied(e.getCode());
        }
        // 告诉 nginx 别缓冲（location 里也关了）
        response.setHeader("X-Accel-Buffering", "no");
        // 浏览器自己重连时带 Last-Event-ID 头；页面新建的连接（被关掉以后重连）用参数带
        String lastEventId = lastEventHeader != null && !lastEventHeader.isBlank() ? lastEventHeader : lastEventParam;
        return realtimeHub.connect(loginUser.getId(), lastEventId);
    }
}
