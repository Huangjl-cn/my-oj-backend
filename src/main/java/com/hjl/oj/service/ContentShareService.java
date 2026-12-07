package com.hjl.oj.service;

import com.hjl.oj.model.entity.ContentShare;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * 笔记、题单分享给了谁（只读）。只管记录，能不能看由笔记、题单自己判断（还要是好友）。
 * 类型用 ChatCardTypeEnum 的 note / list
 */
public interface ContentShareService {

    /**
     * 分享给这个人（已经分享过就不动）
     */
    void grant(String type, long resourceId, long ownerId, long userId);

    boolean revoke(String type, long resourceId, long ownerId, long userId);

    boolean isSharedWith(String type, long resourceId, long userId);

    /**
     * 这个人能看的（分享给他的）是哪些
     */
    Set<Long> sharedWith(String type, Collection<Long> resourceIds, long userId);

    /**
     * 这篇 / 这个题单分享给了谁，新的在前
     */
    List<ContentShare> recipients(String type, long resourceId, long ownerId);

    /**
     * 分享给我的（某类），新的在前
     */
    List<ContentShare> sharedTo(String type, long userId);

    /**
     * 笔记、题单删掉了
     */
    void removeResource(String type, long resourceId);

    /**
     * 删好友、拉黑：两个人之间互相分享的都去掉
     */
    void removeBetween(long userId, long otherId);

    /**
     * 删用户：他分享出去的和分享给他的都去掉
     */
    void removeUser(long userId);
}
