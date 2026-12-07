package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hjl.oj.chat.ChatProperties;
import com.hjl.oj.chat.ChatRestrictions;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.mapper.FriendRequestMapper;
import com.hjl.oj.mapper.FriendshipMapper;
import com.hjl.oj.mapper.UserBlockMapper;
import com.hjl.oj.model.entity.FriendRequest;
import com.hjl.oj.model.entity.Friendship;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.entity.UserBlock;
import com.hjl.oj.model.enums.FriendRequestStatusEnum;
import com.hjl.oj.model.vo.ChatUserVO;
import com.hjl.oj.model.vo.FriendRequestVO;
import com.hjl.oj.model.vo.FriendVO;
import com.hjl.oj.model.vo.UserCardVO;
import com.hjl.oj.realtime.RealtimeEvents;
import com.hjl.oj.realtime.RealtimeHub;
import com.hjl.oj.service.ChatService;
import com.hjl.oj.service.ContentShareService;
import com.hjl.oj.service.FriendService;
import com.hjl.oj.service.QuestionSubmitService;
import com.hjl.oj.service.RelationService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Collator;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Service
public class FriendServiceImpl implements FriendService {

    public static final String SENT = "sent";

    public static final String FRIENDS = "friends";

    static final String BECAME_FRIENDS = "你们已经是好友了";

    private static final int MAX_REQUESTS_LISTED = 100;

    @Resource
    private FriendRequestMapper friendRequestMapper;

    @Resource
    private FriendshipMapper friendshipMapper;

    @Resource
    private UserBlockMapper userBlockMapper;

    @Resource
    private RelationService relationService;

    @Resource
    private ChatService chatService;

    @Resource
    private UserService userService;

    @Resource
    private QuestionSubmitService questionSubmitService;

    @Resource
    private RealtimeHub realtimeHub;

    @Resource
    private ContentShareService contentShareService;

    @Resource
    private ChatProperties chatProperties;

    @Resource
    private ChatRestrictions chatRestrictions;

    // region 申请

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String sendRequest(long targetId, User loginUser) {
        long me = loginUser.getId();
        ThrowUtils.throwIf(targetId == me, ErrorCode.PARAMS_ERROR, "不能加自己");
        ThrowUtils.throwIf(userService.getById(targetId) == null, ErrorCode.NOT_FOUND_ERROR, "用户不存在");
        ThrowUtils.throwIf(relationService.hasBlocked(me, targetId), ErrorCode.FORBIDDEN_ERROR, "你已拉黑对方");
        ThrowUtils.throwIf(relationService.hasBlocked(targetId, me), ErrorCode.FORBIDDEN_ERROR, "对方不接收你的好友申请");
        if (relationService.isFriend(me, targetId)) {
            return FRIENDS;
        }
        // 对方已经申请过我：直接成为好友
        FriendRequest incoming = relationService.pendingRequest(targetId, me);
        if (incoming != null) {
            accept(incoming);
            return FRIENDS;
        }
        if (relationService.pendingRequest(me, targetId) != null) {
            return SENT;
        }
        // 被禁止私信、被多人举报还没处理：不能再申请（对方先申请的上面已经直接通过了）
        String muted = ChatRestrictions.mutedRefusal(loginUser);
        ThrowUtils.throwIf(muted != null, ErrorCode.FORBIDDEN_ERROR, muted);
        ThrowUtils.throwIf(chatRestrictions.isPaused(me), ErrorCode.FORBIDDEN_ERROR, ChatRestrictions.PAUSED_REQUEST);
        Date now = new Date();
        Date cooldownStart = daysBefore(now, chatProperties.getRequestCooldownDays());
        boolean ignoredLately = friendRequestMapper.exists(new QueryWrapper<FriendRequest>()
                .eq("fromUserId", me).eq("toUserId", targetId)
                .eq("status", FriendRequestStatusEnum.IGNORED.getValue())
                .ge("handleTime", cooldownStart));
        ThrowUtils.throwIf(ignoredLately, ErrorCode.FORBIDDEN_ERROR, "刚申请过，过几天再试");
        long recent = friendRequestMapper.selectCount(new QueryWrapper<FriendRequest>()
                .eq("fromUserId", me).ge("createTime", daysBefore(now, 1)));
        ThrowUtils.throwIf(recent >= chatProperties.getFriendRequestsPerDay(), ErrorCode.FORBIDDEN_ERROR,
                "今天申请太多了，明天再来");

        // 过期没处理的那条收起来，才能再建一条待处理的
        closePending(me, targetId, FriendRequestStatusEnum.EXPIRED);
        FriendRequest request = new FriendRequest();
        request.setFromUserId(me);
        request.setToUserId(targetId);
        request.setStatus(FriendRequestStatusEnum.PENDING.getValue());
        request.setPendingKey(RelationServiceImpl.pendingKey(me, targetId));
        request.setCreateTime(now);
        try {
            friendRequestMapper.insert(request);
        } catch (DuplicateKeyException e) {
            return SENT;
        }
        realtimeHub.publish(List.of(targetId), RealtimeEvents.FRIEND, Map.of("kind", "request"));
        return SENT;
    }

    @Override
    public List<FriendRequestVO> listRequests(User loginUser) {
        List<FriendRequest> requests = friendRequestMapper.selectList(new QueryWrapper<FriendRequest>()
                .eq("toUserId", loginUser.getId())
                .eq("status", FriendRequestStatusEnum.PENDING.getValue())
                .ge("createTime", daysBefore(new Date(), chatProperties.getRequestExpireDays()))
                .orderByDesc("id")
                .last("LIMIT " + MAX_REQUESTS_LISTED));
        if (requests.isEmpty()) {
            return new ArrayList<>();
        }
        Map<Long, User> users = usersById(requests.stream().map(FriendRequest::getFromUserId).toList());
        List<FriendRequestVO> result = new ArrayList<>();
        for (FriendRequest request : requests) {
            User from = users.get(request.getFromUserId());
            if (from == null) {
                continue;
            }
            FriendRequestVO vo = new FriendRequestVO();
            vo.setId(request.getId());
            vo.setUser(ChatServiceImpl.toUserVO(from));
            vo.setCreateTime(request.getCreateTime());
            result.add(vo);
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean handleRequest(long requestId, boolean accept, User loginUser) {
        FriendRequest request = friendRequestMapper.selectById(requestId);
        ThrowUtils.throwIf(request == null || !Objects.equals(request.getToUserId(), loginUser.getId()),
                ErrorCode.NOT_FOUND_ERROR, "申请不存在");
        int status = request.getStatus() == null ? -1 : request.getStatus();
        if (status == FriendRequestStatusEnum.ACCEPTED.getValue() && accept) {
            return true;
        }
        if (status == FriendRequestStatusEnum.IGNORED.getValue() && !accept) {
            return true;
        }
        ThrowUtils.throwIf(status != FriendRequestStatusEnum.PENDING.getValue(), ErrorCode.FORBIDDEN_ERROR,
                "申请已失效");
        if (relationService.isExpired(request)) {
            close(request, FriendRequestStatusEnum.EXPIRED);
            throw new BusinessException(ErrorCode.FORBIDDEN_ERROR, "申请已过期");
        }
        if (!accept) {
            close(request, FriendRequestStatusEnum.IGNORED);
            return true;
        }
        long fromId = request.getFromUserId();
        long me = loginUser.getId();
        boolean usable = userService.getById(fromId) != null
                && !relationService.hasBlocked(fromId, me);
        if (!usable) {
            close(request, FriendRequestStatusEnum.EXPIRED);
            throw new BusinessException(ErrorCode.FORBIDDEN_ERROR, "申请已失效");
        }
        ThrowUtils.throwIf(relationService.hasBlocked(me, fromId), ErrorCode.FORBIDDEN_ERROR, "先把对方移出黑名单");
        accept(request);
        return true;
    }

    // endregion

    // region 好友

    @Override
    public List<FriendVO> listFriends(User loginUser) {
        List<Friendship> rows = friendshipMapper.selectList(new QueryWrapper<Friendship>()
                .eq("userId", loginUser.getId()));
        if (rows.isEmpty()) {
            return new ArrayList<>();
        }
        List<Long> ids = rows.stream().map(Friendship::getFriendId).toList();
        Map<Long, User> users = usersById(ids);
        Map<Long, Long> solved = questionSubmitService.countSolvedByUsers(users.keySet());
        List<FriendVO> result = new ArrayList<>();
        for (Friendship row : rows) {
            User friend = users.get(row.getFriendId());
            if (friend == null) {
                continue;
            }
            FriendVO vo = new FriendVO();
            vo.setUserId(friend.getId());
            vo.setUserName(friend.getUserName());
            vo.setUserAvatar(friend.getUserAvatar());
            vo.setUserProfile(friend.getUserProfile());
            vo.setRemark(row.getRemark());
            vo.setSolvedCount(solved.getOrDefault(friend.getId(), 0L));
            vo.setCreateTime(row.getCreateTime());
            result.add(vo);
        }
        // 按显示的名字（有备注用备注）排，中文按拼音
        Collator collator = Collator.getInstance(Locale.CHINA);
        result.sort(Comparator.comparing(FriendServiceImpl::displayName, collator));
        return result;
    }

    @Override
    public boolean setRemark(long friendId, String remark, User loginUser) {
        Friendship row = friendshipMapper.selectOne(new QueryWrapper<Friendship>()
                .eq("userId", loginUser.getId()).eq("friendId", friendId));
        ThrowUtils.throwIf(row == null, ErrorCode.NOT_FOUND_ERROR, "对方不是你的好友");
        String value = StringUtils.trimToNull(remark);
        int max = chatProperties.getRemarkMaxLength();
        ThrowUtils.throwIf(value != null && value.length() > max, ErrorCode.PARAMS_ERROR, "备注最多 " + max + " 个字");
        // 清空时要写成 null：updateById 会跳过 null 字段
        friendshipMapper.update(null, new UpdateWrapper<Friendship>().eq("id", row.getId()).set("remark", value));
        realtimeHub.publish(List.of(loginUser.getId()), RealtimeEvents.FRIEND, Map.of("kind", "remark"));
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteFriend(long friendId, User loginUser) {
        long me = loginUser.getId();
        separate(me, friendId);
        realtimeHub.publish(List.of(me), RealtimeEvents.FRIEND, Map.of("kind", "removed"));
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean block(long targetId, User loginUser) {
        long me = loginUser.getId();
        ThrowUtils.throwIf(targetId == me, ErrorCode.PARAMS_ERROR, "不能拉黑自己");
        ThrowUtils.throwIf(userService.getById(targetId) == null, ErrorCode.NOT_FOUND_ERROR, "用户不存在");
        if (!relationService.hasBlocked(me, targetId)) {
            UserBlock block = new UserBlock();
            block.setUserId(me);
            block.setBlockedId(targetId);
            block.setCreateTime(new Date());
            try {
                userBlockMapper.insert(block);
            } catch (DuplicateKeyException e) {
                // 两个标签页同时拉黑：已经有了
            }
        }
        separate(me, targetId);
        realtimeHub.publish(List.of(me), RealtimeEvents.FRIEND, Map.of("kind", "blocked"));
        return true;
    }

    @Override
    public boolean unblock(long targetId, User loginUser) {
        userBlockMapper.delete(new QueryWrapper<UserBlock>()
                .eq("userId", loginUser.getId()).eq("blockedId", targetId));
        realtimeHub.publish(List.of(loginUser.getId()), RealtimeEvents.FRIEND, Map.of("kind", "blocked"));
        return true;
    }

    @Override
    public List<ChatUserVO> listBlocked(User loginUser) {
        List<UserBlock> rows = userBlockMapper.selectList(new QueryWrapper<UserBlock>()
                .eq("userId", loginUser.getId()).orderByDesc("id"));
        if (rows.isEmpty()) {
            return new ArrayList<>();
        }
        Map<Long, User> users = usersById(rows.stream().map(UserBlock::getBlockedId).toList());
        return rows.stream()
                .map(row -> users.get(row.getBlockedId()))
                .filter(Objects::nonNull)
                .map(ChatServiceImpl::toUserVO)
                .toList();
    }

    // endregion

    // region 用户卡片

    @Override
    public UserCardVO getCard(long userId, User loginUser) {
        User user = userService.getById(userId);
        ThrowUtils.throwIf(user == null, ErrorCode.NOT_FOUND_ERROR, "用户不存在");
        return toCard(user, loginUser.getId());
    }

    @Override
    public UserCardVO findByAccount(String account, User loginUser) {
        String value = StringUtils.trimToNull(account);
        ThrowUtils.throwIf(value == null, ErrorCode.PARAMS_ERROR, "请输入账号");
        User user = userService.getOne(new QueryWrapper<User>().eq("userAccount", value), false);
        return user == null ? null : toCard(user, loginUser.getId());
    }

    // endregion

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void removeUser(long userId) {
        friendshipMapper.delete(new QueryWrapper<Friendship>()
                .eq("userId", userId).or().eq("friendId", userId));
        friendRequestMapper.delete(new QueryWrapper<FriendRequest>()
                .eq("fromUserId", userId).or().eq("toUserId", userId));
        userBlockMapper.delete(new QueryWrapper<UserBlock>()
                .eq("userId", userId).or().eq("blockedId", userId));
        contentShareService.removeUser(userId);
        chatService.removeUser(userId);
    }

    /**
     * 通过一条申请：两边各存一行好友关系，在会话里加一句系统提示，告诉两边
     */
    private void accept(FriendRequest request) {
        long fromId = request.getFromUserId();
        long toId = request.getToUserId();
        addFriendship(fromId, toId);
        addFriendship(toId, fromId);
        close(request, FriendRequestStatusEnum.ACCEPTED);
        // 反方向也有待处理的申请：一起算通过
        closePending(toId, fromId, FriendRequestStatusEnum.ACCEPTED);
        chatService.addSystemMessage(toId, fromId, BECAME_FRIENDS);
        realtimeHub.publish(List.of(fromId, toId), RealtimeEvents.FRIEND, Map.of("kind", "added"));
    }

    /**
     * 删好友 / 拉黑：两边的好友关系、待处理的申请、互相分享的笔记和题单都去掉，回到陌生人「各能先发一条」
     */
    private void separate(long me, long other) {
        friendshipMapper.delete(new QueryWrapper<Friendship>()
                .and(w -> w.eq("userId", me).eq("friendId", other))
                .or(w -> w.eq("userId", other).eq("friendId", me)));
        closePending(me, other, FriendRequestStatusEnum.EXPIRED);
        closePending(other, me, FriendRequestStatusEnum.EXPIRED);
        chatService.resetGreetings(me, other);
        contentShareService.removeBetween(me, other);
    }

    private void addFriendship(long userId, long friendId) {
        if (relationService.isFriend(userId, friendId)) {
            return;
        }
        Friendship row = new Friendship();
        row.setUserId(userId);
        row.setFriendId(friendId);
        row.setCreateTime(new Date());
        try {
            friendshipMapper.insert(row);
        } catch (DuplicateKeyException e) {
            // 并发时另一边已经加上了
        }
    }

    private void close(FriendRequest request, FriendRequestStatusEnum status) {
        friendRequestMapper.update(null, new UpdateWrapper<FriendRequest>()
                .eq("id", request.getId())
                .set("status", status.getValue())
                .set("pendingKey", null)
                .set("handleTime", new Date()));
    }

    /**
     * 把 from → to 的待处理申请（过没过期都算）收起来
     */
    private void closePending(long fromId, long toId, FriendRequestStatusEnum status) {
        friendRequestMapper.update(null, new UpdateWrapper<FriendRequest>()
                .eq("pendingKey", RelationServiceImpl.pendingKey(fromId, toId))
                .set("status", status.getValue())
                .set("pendingKey", null)
                .set("handleTime", new Date()));
    }

    private UserCardVO toCard(User user, long me) {
        UserCardVO card = new UserCardVO();
        long id = user.getId();
        card.setId(id);
        card.setUserName(user.getUserName());
        card.setUserAvatar(user.getUserAvatar());
        card.setUserProfile(user.getUserProfile());
        card.setUserRole(user.getUserRole());
        card.setSolvedCount(questionSubmitService.countSolvedByUsers(List.of(id)).getOrDefault(id, 0L));
        card.setSelf(id == me);
        if (id == me) {
            card.setFriend(false);
            card.setBlocked(false);
            card.setRequestSent(false);
            return card;
        }
        Friendship friendship = relationService.friendships(me, List.of(id)).get(id);
        card.setFriend(friendship != null);
        card.setRemark(friendship == null ? null : friendship.getRemark());
        card.setBlocked(relationService.hasBlocked(me, id));
        card.setRequestSent(relationService.pendingRequest(me, id) != null);
        FriendRequest incoming = relationService.pendingRequest(id, me);
        card.setRequestId(incoming == null ? null : incoming.getId());
        return card;
    }

    private Map<Long, User> usersById(List<Long> ids) {
        Map<Long, User> users = new HashMap<>();
        if (!ids.isEmpty()) {
            userService.listByIds(ids).forEach(user -> users.put(user.getId(), user));
        }
        return users;
    }

    private static String displayName(FriendVO friend) {
        String name = StringUtils.isNotBlank(friend.getRemark()) ? friend.getRemark() : friend.getUserName();
        return name == null ? "" : name;
    }

    private static Date daysBefore(Date now, int days) {
        return new Date(now.getTime() - Duration.ofDays(days).toMillis());
    }
}
