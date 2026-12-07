package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hjl.oj.chat.ChatProperties;
import com.hjl.oj.mapper.FriendRequestMapper;
import com.hjl.oj.mapper.FriendshipMapper;
import com.hjl.oj.mapper.UserBlockMapper;
import com.hjl.oj.model.entity.FriendRequest;
import com.hjl.oj.model.entity.Friendship;
import com.hjl.oj.model.entity.UserBlock;
import com.hjl.oj.model.enums.FriendRequestStatusEnum;
import com.hjl.oj.service.RelationService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class RelationServiceImpl implements RelationService {

    @Resource
    private FriendshipMapper friendshipMapper;

    @Resource
    private UserBlockMapper userBlockMapper;

    @Resource
    private FriendRequestMapper friendRequestMapper;

    @Resource
    private ChatProperties chatProperties;

    @Override
    public boolean isFriend(long userId, long otherId) {
        return friendshipMapper.exists(new QueryWrapper<Friendship>()
                .eq("userId", userId).eq("friendId", otherId));
    }

    @Override
    public Map<Long, Friendship> friendships(long userId, Collection<Long> otherIds) {
        if (otherIds == null || otherIds.isEmpty()) {
            return new HashMap<>();
        }
        return friendshipMapper.selectList(new QueryWrapper<Friendship>()
                        .eq("userId", userId).in("friendId", new HashSet<>(otherIds)))
                .stream()
                .collect(Collectors.toMap(Friendship::getFriendId, Function.identity(), (a, b) -> a));
    }

    @Override
    public boolean hasBlocked(long userId, long otherId) {
        return userBlockMapper.exists(new QueryWrapper<UserBlock>()
                .eq("userId", userId).eq("blockedId", otherId));
    }

    @Override
    public Set<Long> blockedAmong(long userId, Collection<Long> otherIds) {
        if (otherIds == null || otherIds.isEmpty()) {
            return new HashSet<>();
        }
        return userBlockMapper.selectList(new QueryWrapper<UserBlock>()
                        .eq("userId", userId).in("blockedId", new HashSet<>(otherIds)))
                .stream()
                .map(UserBlock::getBlockedId)
                .collect(Collectors.toSet());
    }

    @Override
    public FriendRequest pendingRequest(long fromUserId, long toUserId) {
        FriendRequest request = friendRequestMapper.selectOne(new QueryWrapper<FriendRequest>()
                .eq("pendingKey", pendingKey(fromUserId, toUserId)));
        return request == null || isExpired(request) ? null : request;
    }

    @Override
    public Map<Long, Long> pendingRequestsFrom(Collection<Long> fromUserIds, long toUserId) {
        if (fromUserIds == null || fromUserIds.isEmpty()) {
            return new HashMap<>();
        }
        return friendRequestMapper.selectList(pendingQuery()
                        .eq("toUserId", toUserId).in("fromUserId", new HashSet<>(fromUserIds)))
                .stream()
                .collect(Collectors.toMap(FriendRequest::getFromUserId, FriendRequest::getId, (a, b) -> a));
    }

    @Override
    public Set<Long> pendingRequestsTo(long fromUserId, Collection<Long> toUserIds) {
        if (toUserIds == null || toUserIds.isEmpty()) {
            return new HashSet<>();
        }
        return friendRequestMapper.selectList(pendingQuery()
                        .eq("fromUserId", fromUserId).in("toUserId", new HashSet<>(toUserIds)))
                .stream()
                .map(FriendRequest::getToUserId)
                .collect(Collectors.toSet());
    }

    @Override
    public long countPendingTo(long userId) {
        return friendRequestMapper.selectCount(pendingQuery().eq("toUserId", userId));
    }

    @Override
    public boolean isExpired(FriendRequest request) {
        return request.getCreateTime() != null && request.getCreateTime().before(expireBefore());
    }

    static String pendingKey(long fromUserId, long toUserId) {
        return fromUserId + ":" + toUserId;
    }

    private QueryWrapper<FriendRequest> pendingQuery() {
        return new QueryWrapper<FriendRequest>()
                .eq("status", FriendRequestStatusEnum.PENDING.getValue())
                .ge("createTime", expireBefore());
    }

    private Date expireBefore() {
        return new Date(System.currentTimeMillis()
                - Duration.ofDays(chatProperties.getRequestExpireDays()).toMillis());
    }
}
