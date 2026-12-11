package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.hjl.oj.image.ImageKeys;
import com.hjl.oj.mapper.ImageMapper;
import com.hjl.oj.mapper.ImageRefMapper;
import com.hjl.oj.model.entity.Image;
import com.hjl.oj.model.entity.ImageRef;
import com.hjl.oj.model.enums.ImagePurposeEnum;
import com.hjl.oj.service.ImageRefService;
import jakarta.annotation.Resource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 引用按正文重写：先认出正文里的本站图片，再和库里的引用比，多的加、少的删
 */
@Service
public class ImageRefServiceImpl extends ServiceImpl<ImageRefMapper, ImageRef> implements ImageRefService {

    @Resource
    private ImageMapper imageMapper;

    @Override
    public void syncRefs(ImagePurposeEnum refType, long refId, String... texts) {
        Set<String> keys = ImageKeys.keysIn(texts);
        // 聊天图只跟着消息走：抄进笔记、题目也不会一直留着
        Set<Long> wanted = keys.isEmpty() ? Set.of() : imageMapper.selectList(new QueryWrapper<Image>()
                        .select("id")
                        .in("objectKey", keys)
                        .ne("purpose", ImagePurposeEnum.CHAT.getValue()))
                .stream()
                .map(Image::getId)
                .collect(Collectors.toSet());
        List<ImageRef> current = this.list(new QueryWrapper<ImageRef>()
                .eq("refType", refType.getValue())
                .eq("refId", refId));
        Set<Long> have = current.stream().map(ImageRef::getImageId).collect(Collectors.toSet());

        List<Long> stale = current.stream()
                .filter(ref -> !wanted.contains(ref.getImageId()))
                .map(ImageRef::getId)
                .toList();
        if (!stale.isEmpty()) {
            this.removeByIds(stale);
        }
        for (Long imageId : wanted) {
            if (have.contains(imageId)) {
                continue;
            }
            ImageRef ref = new ImageRef();
            ref.setImageId(imageId);
            ref.setRefType(refType.getValue());
            ref.setRefId(refId);
            try {
                this.save(ref);
            } catch (DuplicateKeyException e) {
                // 同一篇内容同时保存了两次，另一次已经加上了
            }
        }
    }

    @Override
    public void clearRefs(ImagePurposeEnum refType, long refId) {
        this.remove(new QueryWrapper<ImageRef>()
                .eq("refType", refType.getValue())
                .eq("refId", refId));
    }
}
