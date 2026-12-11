package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.hjl.oj.mapper.ImageMapper;
import com.hjl.oj.model.entity.Image;
import com.hjl.oj.model.entity.ImageRef;
import com.hjl.oj.model.enums.ImagePurposeEnum;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ImageRefServiceImplTest {

    private static final String A = "/img/check/note/2026/12/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.png";

    private final ImageMapper imageMapper = mock(ImageMapper.class);

    private ImageRefServiceImpl service;

    @BeforeEach
    void setUp() {
        service = spy(new ImageRefServiceImpl());
        ReflectionTestUtils.setField(service, "imageMapper", imageMapper);
        doReturn(true).when(service).save(any(ImageRef.class));
        doReturn(true).when(service).removeByIds(any(Collection.class));
    }

    @Test
    void addsNewImagesAndDropsOnesNoLongerInTheText() {
        when(imageMapper.selectList(any(Wrapper.class))).thenReturn(List.of(image(1L), image(2L)));
        doReturn(List.of(ref(100L, 2L), ref(101L, 3L))).when(service).list(any(Wrapper.class));
        ArgumentCaptor<ImageRef> added = ArgumentCaptor.forClass(ImageRef.class);
        ArgumentCaptor<Collection> removed = ArgumentCaptor.forClass(Collection.class);

        service.syncRefs(ImagePurposeEnum.NOTE, 7L, "![](" + A + ")", "第二张在别处");

        verify(service).save(added.capture());
        assertEquals(1L, added.getValue().getImageId());
        assertEquals("note", added.getValue().getRefType());
        assertEquals(7L, added.getValue().getRefId());
        verify(service).removeByIds(removed.capture());
        assertEquals(List.of(101L), List.copyOf(removed.getValue()));
    }

    @Test
    void chatImagesCopiedIntoTextAreNotKept() {
        when(imageMapper.selectList(any(Wrapper.class))).thenReturn(List.of());
        doReturn(List.of()).when(service).list(any(Wrapper.class));
        ArgumentCaptor<Wrapper> query = ArgumentCaptor.forClass(Wrapper.class);

        service.syncRefs(ImagePurposeEnum.NOTE, 7L, "![](" + A + ")");

        verify(imageMapper).selectList(query.capture());
        AbstractWrapper<?, ?, ?> wrapper = (AbstractWrapper<?, ?, ?>) query.getValue();
        assertTrue(wrapper.getSqlSegment().contains("purpose <>"), wrapper.getSqlSegment());
        assertTrue(wrapper.getParamNameValuePairs().containsValue("chat"));
        verify(service, never()).save(any(ImageRef.class));
    }

    @Test
    void textWithoutImagesRemovesEveryReference() {
        doReturn(List.of(ref(100L, 2L))).when(service).list(any(Wrapper.class));

        service.syncRefs(ImagePurposeEnum.QUESTION, 5L, "纯文字", null);

        verify(imageMapper, never()).selectList(any(Wrapper.class));
        verify(service, never()).save(any(ImageRef.class));
        verify(service).removeByIds(any(Collection.class));
    }

    private static Image image(long id) {
        Image image = new Image();
        image.setId(id);
        return image;
    }

    private static ImageRef ref(long id, long imageId) {
        ImageRef ref = new ImageRef();
        ref.setId(id);
        ref.setImageId(imageId);
        return ref;
    }
}
