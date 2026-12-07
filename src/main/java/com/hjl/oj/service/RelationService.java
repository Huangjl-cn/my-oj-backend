package com.hjl.oj.service;

import com.hjl.oj.model.entity.FriendRequest;
import com.hjl.oj.model.entity.Friendship;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

/**
 * 两个人之间的关系（好友、黑名单、待处理的好友申请），只读。
 * 好友和聊天都要用，单独放在这里，免得 FriendService 和 ChatService 互相依赖
 */
public interface RelationService {

    boolean isFriend(long userId, long otherId);

    /**
     * 我和这些人里谁是好友：好友的 id → 我这边的那行（带备注）
     */
    Map<Long, Friendship> friendships(long userId, Collection<Long> otherIds);

    /**
     * userId 拉黑了 otherId
     */
    boolean hasBlocked(long userId, long otherId);

    /**
     * 这些人里我拉黑了谁
     */
    Set<Long> blockedAmong(long userId, Collection<Long> otherIds);

    /**
     * from 发给 to 的、还没过期的待处理申请；没有就是 null
     */
    FriendRequest pendingRequest(long fromUserId, long toUserId);

    /**
     * 这些人发给我的、还没过期的待处理申请：申请人 id → 申请 id
     */
    Map<Long, Long> pendingRequestsFrom(Collection<Long> fromUserIds, long toUserId);

    /**
     * 我发给这些人里谁的申请还在等处理
     */
    Set<Long> pendingRequestsTo(long fromUserId, Collection<Long> toUserIds);

    /**
     * 别人发给我的、还没过期的待处理申请个数
     */
    long countPendingTo(long userId);

    /**
     * 待处理的申请过期了没有
     */
    boolean isExpired(FriendRequest request);
}
