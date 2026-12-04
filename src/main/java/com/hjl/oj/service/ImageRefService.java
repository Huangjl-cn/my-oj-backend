package com.hjl.oj.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.hjl.oj.model.entity.ImageRef;
import com.hjl.oj.model.enums.ImagePurposeEnum;

/**
 * 记哪张图被哪篇内容用着：清理时只删没人用的图，笔记、题目里的图跟着内容能不能看走
 */
public interface ImageRefService extends IService<ImageRef> {

    /**
     * 内容保存后调用：按正文里出现的本站图片地址，重写这篇内容的引用
     *
     * @param texts 这篇内容的全部正文（题目是题面和题解）
     */
    void syncRefs(ImagePurposeEnum refType, long refId, String... texts);

    /**
     * 内容删掉后调用：这篇内容不再用任何图
     */
    void clearRefs(ImagePurposeEnum refType, long refId);
}
