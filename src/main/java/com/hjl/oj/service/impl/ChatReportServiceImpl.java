package com.hjl.oj.service.impl;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hjl.oj.chat.ChatProperties;
import com.hjl.oj.chat.ChatRestrictions;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.mapper.ChatMemberMapper;
import com.hjl.oj.mapper.ChatMessageMapper;
import com.hjl.oj.mapper.ChatReportMapper;
import com.hjl.oj.model.dto.report.ChatReportHandleRequest;
import com.hjl.oj.model.dto.report.ChatReportQueryRequest;
import com.hjl.oj.model.dto.report.ChatReportRequest;
import com.hjl.oj.model.entity.ChatMember;
import com.hjl.oj.model.entity.ChatMessage;
import com.hjl.oj.model.entity.ChatReport;
import com.hjl.oj.model.entity.Notification;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ChatMessageTypeEnum;
import com.hjl.oj.model.enums.ChatReportReasonEnum;
import com.hjl.oj.model.enums.ChatReportStatusEnum;
import com.hjl.oj.model.enums.ChatReportTargetEnum;
import com.hjl.oj.model.enums.ImagePurposeEnum;
import com.hjl.oj.model.enums.NotificationResultEnum;
import com.hjl.oj.model.enums.NotificationTypeEnum;
import com.hjl.oj.model.enums.UserRoleEnum;
import com.hjl.oj.model.vo.ChatMessageVO;
import com.hjl.oj.model.vo.ChatReportVO;
import com.hjl.oj.model.vo.ChatUserVO;
import com.hjl.oj.service.ChatReportService;
import com.hjl.oj.service.ChatService;
import com.hjl.oj.service.FriendService;
import com.hjl.oj.service.ImageRefService;
import com.hjl.oj.service.NotificationService;
import com.hjl.oj.service.RelationService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class ChatReportServiceImpl implements ChatReportService {

    /**
     * 补充说明最多几个字
     */
    static final int MAX_DETAIL_LENGTH = 200;

    /**
     * 管理员看被举报的消息时，前后各带几条
     */
    static final int CONTEXT_SIZE = 5;

    private static final int MAX_PAGE_SIZE = 50;

    static final String PENALTY_NONE = "none";

    static final String PENALTY_MUTE = "mute";

    static final String PENALTY_BAN = "ban";

    static final String RESULT_DELETE = "delete";

    static final String RESULT_CLEAR = "clear";

    static final String RESULT_REJECT = "reject";

    static final String RESULT_TOGETHER = "together";

    @Resource
    private ChatReportMapper reportMapper;

    @Resource
    private ChatMessageMapper messageMapper;

    @Resource
    private ChatMemberMapper memberMapper;

    @Resource
    private UserService userService;

    @Resource
    private ChatService chatService;

    @Resource
    private FriendService friendService;

    @Resource
    private RelationService relationService;

    @Resource
    private ImageRefService imageRefService;

    @Resource
    private ChatProperties chatProperties;

    @Resource
    private NotificationService notificationService;

    // region 举报

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean report(ChatReportRequest request, User loginUser) {
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR);
        ChatReportReasonEnum reason = ChatReportReasonEnum.of(request.getReason());
        ThrowUtils.throwIf(reason == null, ErrorCode.PARAMS_ERROR, "选一个原因");
        ThrowUtils.throwIf((request.getMessageId() == null) == (request.getUserId() == null), ErrorCode.PARAMS_ERROR);
        String detail = StringUtils.trimToNull(request.getDetail());
        ThrowUtils.throwIf(detail != null && detail.length() > MAX_DETAIL_LENGTH, ErrorCode.PARAMS_ERROR,
                "补充说明最多 " + MAX_DETAIL_LENGTH + " 字");
        long me = loginUser.getId();
        Date now = new Date();
        long recent = reportMapper.selectCount(new QueryWrapper<ChatReport>()
                .eq("reporterId", me).ge("createTime", new Date(now.getTime() - Duration.ofDays(1).toMillis())));
        ThrowUtils.throwIf(recent >= chatProperties.getReportsPerDay(), ErrorCode.FORBIDDEN_ERROR,
                "今天举报太多了，明天再来");

        ChatReport report = new ChatReport();
        report.setReporterId(me);
        report.setReason(reason.getValue());
        report.setDetail(detail);
        report.setStatus(ChatReportStatusEnum.PENDING.getValue());
        report.setCreateTime(now);
        if (request.getMessageId() != null) {
            fillMessage(report, request.getMessageId(), me);
        } else {
            fillProfile(report, request.getUserId(), me);
        }
        try {
            reportMapper.insert(report);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "你已经举报过这条消息了");
        }
        if (Boolean.TRUE.equals(request.getBlock()) && !relationService.hasBlocked(me, report.getTargetUserId())
                && userService.getById(report.getTargetUserId()) != null) {
            friendService.block(report.getTargetUserId(), loginUser);
        }
        return true;
    }

    /**
     * 举报消息：只能是我所在的会话里、别人发的、没撤回的；存下当时的样子（卡片用快照）
     */
    private void fillMessage(ChatReport report, long messageId, long me) {
        ChatMessage message = messageMapper.selectById(messageId);
        ThrowUtils.throwIf(message == null, ErrorCode.NOT_FOUND_ERROR, "消息不存在");
        ChatMember mine = memberMapper.selectOne(new QueryWrapper<ChatMember>()
                .eq("conversationId", message.getConversationId()).eq("userId", me));
        ThrowUtils.throwIf(mine == null, ErrorCode.NOT_FOUND_ERROR, "消息不存在");
        ThrowUtils.throwIf(message.getSenderId() == me
                        || ChatMessageTypeEnum.SYSTEM.getValue().equals(message.getType()),
                ErrorCode.PARAMS_ERROR, "这条消息不能举报");
        ThrowUtils.throwIf(message.getRecalled() != null && message.getRecalled() != 0, ErrorCode.FORBIDDEN_ERROR,
                "消息已经撤回了");
        report.setTargetType(ChatReportTargetEnum.MESSAGE.getValue());
        report.setTargetUserId(message.getSenderId());
        report.setMessageId(messageId);
        report.setConversationId(message.getConversationId());
        report.setSnapshot(JSONUtil.toJsonStr(ChatServiceImpl.toMessageVO(message)));
    }

    /**
     * 举报资料：存下当时的昵称、头像、简介；同一个人没处理完之前不重复举报
     */
    private void fillProfile(ChatReport report, long userId, long me) {
        ThrowUtils.throwIf(userId == me, ErrorCode.PARAMS_ERROR, "不能举报自己");
        User target = userService.getById(userId);
        ThrowUtils.throwIf(target == null, ErrorCode.NOT_FOUND_ERROR, "用户不存在");
        boolean pending = reportMapper.exists(new QueryWrapper<ChatReport>()
                .eq("reporterId", me).eq("targetUserId", userId)
                .eq("targetType", ChatReportTargetEnum.USER.getValue())
                .eq("status", ChatReportStatusEnum.PENDING.getValue()));
        ThrowUtils.throwIf(pending, ErrorCode.OPERATION_ERROR, "你已经举报过了，等管理员处理");
        report.setTargetType(ChatReportTargetEnum.USER.getValue());
        report.setTargetUserId(userId);
        ChatUserVO profile = new ChatUserVO();
        profile.setId(userId);
        profile.setUserName(target.getUserName());
        profile.setUserAvatar(target.getUserAvatar());
        profile.setUserProfile(target.getUserProfile());
        report.setSnapshot(JSONUtil.toJsonStr(profile));
    }

    // endregion

    // region 管理员

    @Override
    public Page<ChatReportVO> listReports(ChatReportQueryRequest request) {
        ChatReportQueryRequest query = request == null ? new ChatReportQueryRequest() : request;
        int status = query.getStatus() == null ? ChatReportStatusEnum.PENDING.getValue() : query.getStatus();
        long current = Math.max(1, query.getCurrent());
        long size = Math.max(1, Math.min(MAX_PAGE_SIZE, query.getPageSize()));
        QueryWrapper<ChatReport> wrapper = new QueryWrapper<ChatReport>()
                .eq("status", status)
                .eq(query.getTargetUserId() != null, "targetUserId", query.getTargetUserId());
        // 待处理的按先来后到；处理过的新的在前
        if (status == ChatReportStatusEnum.PENDING.getValue()) {
            wrapper.orderByAsc("id");
        } else {
            wrapper.orderByDesc("handleTime").orderByDesc("id");
        }
        Page<ChatReport> page = reportMapper.selectPage(new Page<>(current, size), wrapper);
        Page<ChatReportVO> result = new Page<>(current, size, page.getTotal());
        result.setRecords(toVOs(page.getRecords()));
        return result;
    }

    @Override
    public ChatReportVO getReport(long id) {
        ChatReport report = reportMapper.selectById(id);
        ThrowUtils.throwIf(report == null, ErrorCode.NOT_FOUND_ERROR, "举报不存在");
        ChatReportVO vo = toVOs(List.of(report)).getFirst();
        if (report.getMessageId() != null && report.getConversationId() != null) {
            vo.setContext(context(report.getConversationId(), report.getMessageId()));
        }
        long targetId = report.getTargetUserId();
        vo.setTargetTotal(Math.toIntExact(reportMapper.selectCount(new QueryWrapper<ChatReport>()
                .eq("targetUserId", targetId))));
        vo.setTargetMutedUntil(ChatRestrictions.mutedUntil(userService.getById(targetId)));
        return vo;
    }

    /**
     * 被举报的消息和前后各几条（只是举报人和被举报人这段聊天，举报人本来就看得到）
     */
    private List<ChatMessageVO> context(long conversationId, long messageId) {
        List<ChatMessage> before = new ArrayList<>(messageMapper.selectList(new QueryWrapper<ChatMessage>()
                .eq("conversationId", conversationId).lt("id", messageId)
                .orderByDesc("id").last("LIMIT " + CONTEXT_SIZE)));
        Collections.reverse(before);
        List<ChatMessage> rows = new ArrayList<>(before);
        ChatMessage message = messageMapper.selectById(messageId);
        if (message != null) {
            rows.add(message);
        }
        rows.addAll(messageMapper.selectList(new QueryWrapper<ChatMessage>()
                .eq("conversationId", conversationId).gt("id", messageId)
                .orderByAsc("id").last("LIMIT " + CONTEXT_SIZE)));
        return rows.stream().map(ChatServiceImpl::toMessageVO).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean handle(ChatReportHandleRequest request, User admin) {
        ThrowUtils.throwIf(request == null || request.getId() == null, ErrorCode.PARAMS_ERROR);
        ChatReport report = reportMapper.selectById(request.getId());
        ThrowUtils.throwIf(report == null, ErrorCode.NOT_FOUND_ERROR, "举报不存在");
        ThrowUtils.throwIf(report.getStatus() != ChatReportStatusEnum.PENDING.getValue(), ErrorCode.OPERATION_ERROR,
                "这条举报已经处理过了");
        boolean reject = Boolean.TRUE.equals(request.getReject());
        String penalty = StringUtils.defaultIfBlank(request.getPenalty(), PENALTY_NONE);
        ThrowUtils.throwIf(!reject && !Set.of(PENALTY_NONE, PENALTY_MUTE, PENALTY_BAN).contains(penalty),
                ErrorCode.PARAMS_ERROR, "处罚方式不对");
        int status = reject ? ChatReportStatusEnum.REJECTED.getValue() : ChatReportStatusEnum.HANDLED.getValue();
        Date now = new Date();
        // 先占住这条，两个管理员同时处理时只有一个生效
        int claimed = reportMapper.update(null, new UpdateWrapper<ChatReport>()
                .eq("id", report.getId()).eq("status", ChatReportStatusEnum.PENDING.getValue())
                .set("status", status).set("handlerId", admin.getId()).set("handleTime", now));
        ThrowUtils.throwIf(claimed == 0, ErrorCode.OPERATION_ERROR, "这条举报已经处理过了");
        // 通知里写被举报人的名字：先记下，清空资料以后就没了
        User target = userService.getById(report.getTargetUserId());
        String targetName = target == null ? null : target.getUserName();

        List<String> results = new ArrayList<>();
        if (reject) {
            results.add(RESULT_REJECT);
        } else {
            results.addAll(punish(report, request, penalty));
            ThrowUtils.throwIf(results.isEmpty(), ErrorCode.PARAMS_ERROR, "选一种处理方式");
        }
        reportMapper.update(null, new UpdateWrapper<ChatReport>().eq("id", report.getId())
                .set("result", String.join(",", results)));
        List<ChatReport> closed = new ArrayList<>(List.of(report));
        if (Boolean.TRUE.equals(request.getIncludeOthers())) {
            List<ChatReport> others = reportMapper.selectList(new QueryWrapper<ChatReport>()
                    .eq("targetUserId", report.getTargetUserId())
                    .eq("status", ChatReportStatusEnum.PENDING.getValue())
                    .ne("id", report.getId())
                    .orderByAsc("id"));
            // 一条条条件更新，知道结掉了哪几条（要通知举报的人）
            for (ChatReport other : others) {
                int changed = reportMapper.update(null, new UpdateWrapper<ChatReport>()
                        .eq("id", other.getId())
                        .eq("status", ChatReportStatusEnum.PENDING.getValue())
                        .set("status", status)
                        .set("result", reject ? RESULT_REJECT : RESULT_TOGETHER)
                        .set("handlerId", admin.getId())
                        .set("handleTime", now));
                if (changed > 0) {
                    closed.add(other);
                }
            }
        }
        notifyReporters(closed, reject, targetName, admin);
        return true;
    }

    /**
     * 告诉举报的人结果：只说处理了还是没有违规，不说怎么处罚的；同一个人这次结掉几条只发一条，管理员自己举报的不发
     */
    private void notifyReporters(List<ChatReport> closed, boolean reject, String targetName, User admin) {
        NotificationResultEnum result = reject ? NotificationResultEnum.REJECTED : NotificationResultEnum.HANDLED;
        Set<Long> told = new HashSet<>();
        List<Notification> notifications = new ArrayList<>();
        for (ChatReport row : closed) {
            if (Objects.equals(row.getReporterId(), admin.getId()) || !told.add(row.getReporterId())) {
                continue;
            }
            Notification notification = Notification.of(row.getReporterId(), NotificationTypeEnum.REPORT, result,
                    row.getId());
            notification.setSubType(row.getTargetType());
            notification.setTitle(targetName);
            notifications.add(notification);
        }
        notificationService.send(notifications);
    }

    /**
     * 按选的做：删消息、清空资料、禁止私信、封号
     *
     * @return 做了哪些
     */
    private List<String> punish(ChatReport report, ChatReportHandleRequest request, String penalty) {
        List<String> done = new ArrayList<>();
        long targetId = report.getTargetUserId();
        User target = userService.getById(targetId);
        boolean messageReport = ChatReportTargetEnum.MESSAGE.getValue().equals(report.getTargetType());
        if (Boolean.TRUE.equals(request.getDeleteMessage()) && messageReport && report.getMessageId() != null) {
            chatService.removeMessage(report.getMessageId());
            done.add(RESULT_DELETE);
        }
        if (Boolean.TRUE.equals(request.getClearProfile()) && !messageReport && target != null) {
            userService.update(null, new UpdateWrapper<User>().eq("id", targetId)
                    .set("userName", null).set("userAvatar", null).set("userProfile", null));
            // 他传的头像没人用了，过几天被清理
            imageRefService.clearRefs(ImagePurposeEnum.AVATAR, targetId);
            done.add(RESULT_CLEAR);
        }
        if (!PENALTY_NONE.equals(penalty) && target != null) {
            ThrowUtils.throwIf(UserRoleEnum.ADMIN.getValue().equals(target.getUserRole()), ErrorCode.OPERATION_ERROR,
                    "不能处罚管理员");
            if (PENALTY_MUTE.equals(penalty)) {
                Date until = new Date(System.currentTimeMillis()
                        + Duration.ofDays(chatProperties.getMuteDays()).toMillis());
                userService.update(null, new UpdateWrapper<User>().eq("id", targetId).set("chatBanUntil", until));
            } else {
                userService.update(null, new UpdateWrapper<User>().eq("id", targetId)
                        .set("userRole", UserRoleEnum.BAN.getValue()));
            }
            done.add(penalty);
        }
        return done;
    }

    @Override
    public long countPending() {
        return reportMapper.selectCount(new QueryWrapper<ChatReport>()
                .eq("status", ChatReportStatusEnum.PENDING.getValue()));
    }

    // endregion

    /**
     * 转 VO：举报人、被举报人、处理人一次查出，被举报人待处理的条数和人数一条 SQL 算出
     */
    private List<ChatReportVO> toVOs(List<ChatReport> reports) {
        if (reports.isEmpty()) {
            return new ArrayList<>();
        }
        Set<Long> userIds = new HashSet<>();
        Set<Long> targetIds = new HashSet<>();
        for (ChatReport report : reports) {
            userIds.add(report.getReporterId());
            userIds.add(report.getTargetUserId());
            targetIds.add(report.getTargetUserId());
            if (report.getHandlerId() != null) {
                userIds.add(report.getHandlerId());
            }
        }
        Map<Long, User> users = new HashMap<>();
        userService.listByIds(userIds).forEach(user -> users.put(user.getId(), user));
        Map<Long, int[]> pending = new HashMap<>();
        reportMapper.selectMaps(new QueryWrapper<ChatReport>()
                        .select("targetUserId", "COUNT(*) AS total", "COUNT(DISTINCT reporterId) AS reporters")
                        .in("targetUserId", targetIds)
                        .eq("status", ChatReportStatusEnum.PENDING.getValue())
                        .groupBy("targetUserId"))
                .forEach(row -> pending.put(toLong(row.get("targetUserId")),
                        new int[]{(int) toLong(row.get("total")), (int) toLong(row.get("reporters"))}));
        return reports.stream().map(report -> {
            ChatReportVO vo = new ChatReportVO();
            vo.setId(report.getId());
            vo.setTargetType(report.getTargetType());
            vo.setReason(report.getReason());
            ChatReportReasonEnum reason = ChatReportReasonEnum.of(report.getReason());
            vo.setReasonText(reason == null ? report.getReason() : reason.getText());
            vo.setDetail(report.getDetail());
            vo.setStatus(report.getStatus());
            vo.setResult(report.getResult());
            vo.setTargetUserId(report.getTargetUserId());
            User reporter = users.get(report.getReporterId());
            vo.setReporter(reporter == null ? null : ChatServiceImpl.toUserVO(reporter));
            User target = users.get(report.getTargetUserId());
            vo.setTarget(target == null ? null : ChatServiceImpl.toUserVO(target));
            User handler = report.getHandlerId() == null ? null : users.get(report.getHandlerId());
            vo.setHandlerName(handler == null ? null : handler.getUserName());
            if (StringUtils.isNotBlank(report.getSnapshot())) {
                if (ChatReportTargetEnum.MESSAGE.getValue().equals(report.getTargetType())) {
                    vo.setMessage(JSONUtil.toBean(report.getSnapshot(), ChatMessageVO.class));
                } else {
                    vo.setProfile(JSONUtil.toBean(report.getSnapshot(), ChatUserVO.class));
                }
            }
            int[] counts = pending.getOrDefault(report.getTargetUserId(), new int[]{0, 0});
            vo.setTargetPending(counts[0]);
            vo.setTargetReporters(counts[1]);
            vo.setHandleTime(report.getHandleTime());
            vo.setCreateTime(report.getCreateTime());
            return vo;
        }).toList();
    }

    private static long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
    }
}
