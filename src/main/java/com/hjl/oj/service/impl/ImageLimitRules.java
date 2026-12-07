package com.hjl.oj.service.impl;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.model.dto.setting.ImageLimits;

/**
 * 图片上传限额每一项允许的范围：默认限额和给某个人单独设的都一样
 */
final class ImageLimitRules {

    static final long MIN_IMAGE_BYTES = 100L * 1024;

    static final int MAX_DAILY_COUNT = 10_000;

    static final long MAX_QUOTA_BYTES = 100L * 1024 * 1024 * 1024;

    private ImageLimitRules() {
    }

    /**
     * 不为空的每一项都要在范围里，超出时报 40000，比如「单张图片上限：100KB～10MB」
     */
    static void check(ImageLimits limits, long hardMaxBytes) {
        if (limits.getMaxBytes() != null) {
            checkBytes(limits.getMaxBytes(), MIN_IMAGE_BYTES, hardMaxBytes, "单张图片上限");
        }
        if (limits.getGifMaxBytes() != null) {
            checkBytes(limits.getGifMaxBytes(), MIN_IMAGE_BYTES, hardMaxBytes, "单张 GIF 上限");
        }
        Integer daily = limits.getDailyCount();
        if (daily != null && (daily < 0 || daily > MAX_DAILY_COUNT)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "每天张数：0 张～" + MAX_DAILY_COUNT + " 张");
        }
        if (limits.getQuotaBytes() != null) {
            checkBytes(limits.getQuotaBytes(), 0, MAX_QUOTA_BYTES, "图片空间");
        }
    }

    private static void checkBytes(long value, long min, long max, String name) {
        if (value < min || value > max) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR,
                    name + "：" + ImageSizes.format(min) + "～" + ImageSizes.format(max));
        }
    }
}
