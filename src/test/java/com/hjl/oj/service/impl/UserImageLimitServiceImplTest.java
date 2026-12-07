package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.image.ImageProperties;
import com.hjl.oj.model.dto.image.UserImageLimitRequest;
import com.hjl.oj.model.dto.setting.ImageLimits;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.entity.UserImageLimit;
import com.hjl.oj.service.SystemSettingService;
import com.hjl.oj.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserImageLimitServiceImplTest {

    private static final long MB = 1024L * 1024;

    private final SystemSettingService settings = mock(SystemSettingService.class);

    private final UserService userService = mock(UserService.class);

    private final User someone = user(1L);

    private final User admin = user(9L);

    private UserImageLimitServiceImpl service;

    @BeforeEach
    void setUp() {
        service = spy(new UserImageLimitServiceImpl());
        ReflectionTestUtils.setField(service, "systemSettingService", settings);
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "imageProperties", new ImageProperties());
        when(settings.getImageLimits()).thenAnswer(call -> ImageLimits.defaults());
        when(userService.getById(1L)).thenReturn(someone);
        when(userService.getById(9L)).thenReturn(admin);
        when(userService.isAdmin(admin)).thenReturn(true);
        doReturn(null).when(service).getById(anyLong());
        doReturn(true).when(service).save(any(UserImageLimit.class));
        doReturn(true).when(service).update(any(Wrapper.class));
        doReturn(true).when(service).removeById(anyLong());
    }

    @Test
    void withoutAPersonalLimitEveryoneGetsTheDefaults() {
        ImageLimits limits = service.getLimits(1L);

        assertEquals(2 * MB, limits.getMaxBytes());
        assertEquals(50, limits.getDailyCount());
    }

    @Test
    void personalValuesReplaceOnlyTheirOwnItems() {
        UserImageLimit own = new UserImageLimit();
        own.setUserId(1L);
        own.setQuotaBytes(1024 * MB);
        own.setDailyCount(0);
        doReturn(own).when(service).getById(1L);

        ImageLimits limits = service.getLimits(1L);

        assertEquals(1024 * MB, limits.getQuotaBytes());
        assertEquals(0, limits.getDailyCount());
        assertEquals(2 * MB, limits.getMaxBytes());
        assertEquals(3 * MB, limits.getGifMaxBytes());
    }

    @Test
    void theFirstSaveAddsARowWithTheEmptyItemsLeftEmpty() {
        ArgumentCaptor<UserImageLimit> saved = ArgumentCaptor.forClass(UserImageLimit.class);

        assertTrue(service.saveLimit(request(1L, null, 500), admin));

        verify(service).save(saved.capture());
        assertEquals(1L, saved.getValue().getUserId());
        assertEquals(500, saved.getValue().getDailyCount());
        assertNull(saved.getValue().getMaxBytes());
        assertEquals(9L, saved.getValue().getUpdatedBy());
        verify(service, never()).update(any(Wrapper.class));
    }

    @Test
    void laterSavesRewriteEveryItem() {
        doReturn(new UserImageLimit()).when(service).getById(1L);

        assertTrue(service.saveLimit(request(1L, 5 * MB, null), admin));

        verify(service).update(any(Wrapper.class));
        verify(service, never()).save(any(UserImageLimit.class));
    }

    @Test
    void leavingEverythingEmptyGoesBackToTheDefaults() {
        assertTrue(service.saveLimit(request(1L, null, null), admin));

        verify(service).removeById(1L);
        verify(service, never()).save(any(UserImageLimit.class));
    }

    @Test
    void refusesUnknownUsersAdminsAndValuesOutOfRange() {
        BusinessException missing = assertThrows(BusinessException.class,
                () -> service.saveLimit(request(2L, null, 5), admin));
        assertEquals(ErrorCode.NOT_FOUND_ERROR.getCode(), missing.getCode());
        assertEquals("用户不存在", missing.getMessage());

        assertMessage(() -> service.saveLimit(request(9L, null, 5), admin), "管理员不受限额");
        assertMessage(() -> service.saveLimit(request(1L, 20 * MB, null), admin), "单张图片上限：100KB～10MB");
        assertMessage(() -> service.saveLimit(request(1L, null, -1), admin), "每天张数：0 张～10000 张");
        assertThrows(BusinessException.class, () -> service.saveLimit(new UserImageLimitRequest(), admin));
        verify(service, never()).save(any(UserImageLimit.class));
        verify(service, never()).removeById(anyLong());
    }

    private static UserImageLimitRequest request(long userId, Long maxBytes, Integer dailyCount) {
        UserImageLimitRequest request = new UserImageLimitRequest();
        request.setUserId(userId);
        request.setMaxBytes(maxBytes);
        request.setDailyCount(dailyCount);
        return request;
    }

    private static void assertMessage(Runnable action, String message) {
        BusinessException error = assertThrows(BusinessException.class, action::run);
        assertEquals(message, error.getMessage());
    }

    private static User user(long id) {
        User user = new User();
        user.setId(id);
        return user;
    }
}
