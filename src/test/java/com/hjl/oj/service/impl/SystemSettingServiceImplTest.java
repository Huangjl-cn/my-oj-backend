package com.hjl.oj.service.impl;

import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.image.ImageProperties;
import com.hjl.oj.model.dto.setting.ImageLimits;
import com.hjl.oj.model.entity.SystemSetting;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.service.SystemSettingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class SystemSettingServiceImplTest {

    private static final long MB = 1024L * 1024;

    private SystemSettingServiceImpl service;

    private final User admin = new User();

    @BeforeEach
    void setUp() {
        service = spy(new SystemSettingServiceImpl());
        ReflectionTestUtils.setField(service, "imageProperties", new ImageProperties());
        doReturn(true).when(service).saveOrUpdate(any(SystemSetting.class));
        admin.setId(9L);
    }

    @Test
    void usesTheDefaultsUntilAnAdminChangesThem() {
        doReturn(null).when(service).getById(SystemSettingService.IMAGE_LIMITS);

        ImageLimits limits = service.getImageLimits();

        assertEquals(2 * MB, limits.getMaxBytes());
        assertEquals(3 * MB, limits.getGifMaxBytes());
        assertEquals(50, limits.getDailyCount());
        assertEquals(200 * MB, limits.getQuotaBytes());
    }

    @Test
    void readsSavedValuesOnceAndFillsTheRestWithDefaults() {
        SystemSetting row = new SystemSetting();
        row.setSettingKey(SystemSettingService.IMAGE_LIMITS);
        row.setSettingValue("{\"dailyCount\":20}");
        doReturn(row).when(service).getById(SystemSettingService.IMAGE_LIMITS);

        assertEquals(20, service.getImageLimits().getDailyCount());
        assertEquals(2 * MB, service.getImageLimits().getMaxBytes());
        verify(service, times(1)).getById(SystemSettingService.IMAGE_LIMITS);
    }

    @Test
    void aBrokenValueFallsBackToTheDefaults() {
        SystemSetting row = new SystemSetting();
        row.setSettingValue("not json");
        doReturn(row).when(service).getById(SystemSettingService.IMAGE_LIMITS);

        assertEquals(50, service.getImageLimits().getDailyCount());
    }

    @Test
    void changesOnlyWhatWasSentAndTakesEffectAtOnce() {
        doReturn(null).when(service).getById(SystemSettingService.IMAGE_LIMITS);
        ImageLimits request = new ImageLimits();
        request.setQuotaBytes(500 * MB);
        ArgumentCaptor<SystemSetting> saved = ArgumentCaptor.forClass(SystemSetting.class);

        ImageLimits updated = service.updateImageLimits(request, admin);

        assertEquals(500 * MB, updated.getQuotaBytes());
        assertEquals(50, updated.getDailyCount());
        assertEquals(500 * MB, service.getImageLimits().getQuotaBytes());
        verify(service).saveOrUpdate(saved.capture());
        assertEquals(SystemSettingService.IMAGE_LIMITS, saved.getValue().getSettingKey());
        assertEquals(9L, saved.getValue().getUpdatedBy());
        assertTrue(saved.getValue().getSettingValue().contains("\"quotaBytes\":" + 500 * MB));
    }

    @Test
    void refusesValuesOutsideTheAllowedRange() {
        doReturn(null).when(service).getById(SystemSettingService.IMAGE_LIMITS);
        ImageLimits tooBig = new ImageLimits();
        tooBig.setMaxBytes(20 * MB);
        ImageLimits negative = new ImageLimits();
        negative.setDailyCount(-1);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateImageLimits(tooBig, admin));
        assertEquals("单张图片上限：100KB～10MB", error.getMessage());
        assertThrows(BusinessException.class, () -> service.updateImageLimits(negative, admin));
        verify(service, never()).saveOrUpdate(any(SystemSetting.class));
        assertEquals(2 * MB, service.getImageLimits().getMaxBytes());
    }
}
