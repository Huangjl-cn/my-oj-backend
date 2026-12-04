package com.hjl.oj.service.impl;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.image.ImageProperties;
import com.hjl.oj.mapper.SystemSettingMapper;
import com.hjl.oj.model.dto.setting.ImageLimits;
import com.hjl.oj.model.entity.SystemSetting;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.service.SystemSettingService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 系统设置：每组设置存一行 JSON；读过一次就留在内存里，改的时候一起换掉
 */
@Slf4j
@Service
public class SystemSettingServiceImpl extends ServiceImpl<SystemSettingMapper, SystemSetting>
        implements SystemSettingService {

    static final long MIN_IMAGE_BYTES = 100L * 1024;

    static final int MAX_DAILY_COUNT = 10_000;

    static final long MAX_QUOTA_BYTES = 100L * 1024 * 1024 * 1024;

    @Resource
    private ImageProperties imageProperties;

    private volatile ImageLimits imageLimits;

    @Override
    public ImageLimits getImageLimits() {
        ImageLimits cached = imageLimits;
        if (cached != null) {
            return copy(cached);
        }
        ImageLimits loaded = ImageLimits.defaults();
        SystemSetting row = this.getById(IMAGE_LIMITS);
        if (row != null) {
            try {
                merge(loaded, JSONUtil.toBean(row.getSettingValue(), ImageLimits.class));
            } catch (RuntimeException e) {
                // 存的值坏了也不能让上传整个用不了：用默认值，管理员重新保存一次就好
                log.error("系统设置 {} 读不出来，先用默认值", IMAGE_LIMITS, e);
            }
        }
        imageLimits = loaded;
        return copy(loaded);
    }

    @Override
    public synchronized ImageLimits updateImageLimits(ImageLimits request, User admin) {
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR);
        ImageLimits next = getImageLimits();
        merge(next, request);
        long hardMax = imageProperties.getHardMaxBytes();
        checkRange(next.getMaxBytes(), MIN_IMAGE_BYTES, hardMax, "单张图片上限");
        checkRange(next.getGifMaxBytes(), MIN_IMAGE_BYTES, hardMax, "单张 GIF 上限");
        checkRange(next.getDailyCount(), 0, MAX_DAILY_COUNT, "每天张数");
        checkRange(next.getQuotaBytes(), 0, MAX_QUOTA_BYTES, "图片空间");

        SystemSetting row = new SystemSetting();
        row.setSettingKey(IMAGE_LIMITS);
        row.setSettingValue(JSONUtil.toJsonStr(next));
        row.setUpdatedBy(admin == null ? null : admin.getId());
        ThrowUtils.throwIf(!this.saveOrUpdate(row), ErrorCode.OPERATION_ERROR, "保存失败");
        imageLimits = next;
        return copy(next);
    }

    private static void checkRange(long value, long min, long max, String name) {
        if (value < min || value > max) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR,
                    name + "：" + describe(min, name) + "～" + describe(max, name));
        }
    }

    private static String describe(long value, String name) {
        if (name.equals("每天张数")) {
            return value + " 张";
        }
        return ImageSizes.format(value);
    }

    /**
     * 把 from 里不为空的项写进 to
     */
    private static void merge(ImageLimits to, ImageLimits from) {
        if (from == null) {
            return;
        }
        if (from.getMaxBytes() != null) {
            to.setMaxBytes(from.getMaxBytes());
        }
        if (from.getGifMaxBytes() != null) {
            to.setGifMaxBytes(from.getGifMaxBytes());
        }
        if (from.getDailyCount() != null) {
            to.setDailyCount(from.getDailyCount());
        }
        if (from.getQuotaBytes() != null) {
            to.setQuotaBytes(from.getQuotaBytes());
        }
    }

    private static ImageLimits copy(ImageLimits source) {
        ImageLimits copy = new ImageLimits();
        merge(copy, source);
        return copy;
    }
}
