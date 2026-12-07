package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.hjl.oj.mapper.ContentShareMapper;
import com.hjl.oj.model.entity.ContentShare;
import com.hjl.oj.service.ContentShareService;
import jakarta.annotation.Resource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ContentShareServiceImpl implements ContentShareService {

    @Resource
    private ContentShareMapper contentShareMapper;

    @Override
    public void grant(String type, long resourceId, long ownerId, long userId) {
        if (isSharedWith(type, resourceId, userId)) {
            return;
        }
        ContentShare share = new ContentShare();
        share.setResourceType(type);
        share.setResourceId(resourceId);
        share.setOwnerId(ownerId);
        share.setUserId(userId);
        share.setCreateTime(new Date());
        try {
            contentShareMapper.insert(share);
        } catch (DuplicateKeyException e) {
            // 同时分享了两次：已经有了
        }
    }

    @Override
    public boolean revoke(String type, long resourceId, long ownerId, long userId) {
        return contentShareMapper.delete(new QueryWrapper<ContentShare>()
                .eq("resourceType", type).eq("resourceId", resourceId)
                .eq("ownerId", ownerId).eq("userId", userId)) > 0;
    }

    @Override
    public boolean isSharedWith(String type, long resourceId, long userId) {
        return contentShareMapper.exists(new QueryWrapper<ContentShare>()
                .eq("resourceType", type).eq("resourceId", resourceId).eq("userId", userId));
    }

    @Override
    public Set<Long> sharedWith(String type, Collection<Long> resourceIds, long userId) {
        if (resourceIds == null || resourceIds.isEmpty()) {
            return new HashSet<>();
        }
        return contentShareMapper.selectList(new QueryWrapper<ContentShare>()
                        .eq("resourceType", type).eq("userId", userId).in("resourceId", new HashSet<>(resourceIds)))
                .stream()
                .map(ContentShare::getResourceId)
                .collect(Collectors.toSet());
    }

    @Override
    public List<ContentShare> recipients(String type, long resourceId, long ownerId) {
        return contentShareMapper.selectList(new QueryWrapper<ContentShare>()
                .eq("resourceType", type).eq("resourceId", resourceId).eq("ownerId", ownerId)
                .orderByDesc("id"));
    }

    @Override
    public List<ContentShare> sharedTo(String type, long userId) {
        return contentShareMapper.selectList(new QueryWrapper<ContentShare>()
                .eq("resourceType", type).eq("userId", userId).orderByDesc("id"));
    }

    @Override
    public void removeResource(String type, long resourceId) {
        contentShareMapper.delete(new QueryWrapper<ContentShare>()
                .eq("resourceType", type).eq("resourceId", resourceId));
    }

    @Override
    public void removeBetween(long userId, long otherId) {
        contentShareMapper.delete(new QueryWrapper<ContentShare>()
                .and(w -> w.eq("ownerId", userId).eq("userId", otherId))
                .or(w -> w.eq("ownerId", otherId).eq("userId", userId)));
    }

    @Override
    public void removeUser(long userId) {
        contentShareMapper.delete(new QueryWrapper<ContentShare>()
                .eq("ownerId", userId).or().eq("userId", userId));
    }
}
