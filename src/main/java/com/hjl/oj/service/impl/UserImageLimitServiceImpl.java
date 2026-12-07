package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.image.ImageProperties;
import com.hjl.oj.mapper.UserImageLimitMapper;
import com.hjl.oj.model.dto.image.UserImageLimitRequest;
import com.hjl.oj.model.dto.setting.ImageLimits;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.entity.UserImageLimit;
import com.hjl.oj.service.SystemSettingService;
import com.hjl.oj.service.UserImageLimitService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

@Service
public class UserImageLimitServiceImpl extends ServiceImpl<UserImageLimitMapper, UserImageLimit>
        implements UserImageLimitService {

    @Resource
    private SystemSettingService systemSettingService;

    @Resource
    private UserService userService;

    @Resource
    private ImageProperties imageProperties;

    @Override
    public ImageLimits getLimits(long userId) {
        ImageLimits limits = systemSettingService.getImageLimits();
        UserImageLimit own = this.getById(userId);
        if (own == null) {
            return limits;
        }
        if (own.getMaxBytes() != null) {
            limits.setMaxBytes(own.getMaxBytes());
        }
        if (own.getGifMaxBytes() != null) {
            limits.setGifMaxBytes(own.getGifMaxBytes());
        }
        if (own.getDailyCount() != null) {
            limits.setDailyCount(own.getDailyCount());
        }
        if (own.getQuotaBytes() != null) {
            limits.setQuotaBytes(own.getQuotaBytes());
        }
        return limits;
    }

    @Override
    public boolean saveLimit(UserImageLimitRequest request, User admin) {
        ThrowUtils.throwIf(request == null || request.getUserId() == null || request.getUserId() <= 0,
                ErrorCode.PARAMS_ERROR);
        User target = userService.getById(request.getUserId());
        ThrowUtils.throwIf(target == null, ErrorCode.NOT_FOUND_ERROR, "用户不存在");
        ThrowUtils.throwIf(userService.isAdmin(target), ErrorCode.PARAMS_ERROR, "管理员不受限额");

        ImageLimits values = new ImageLimits();
        values.setMaxBytes(request.getMaxBytes());
        values.setGifMaxBytes(request.getGifMaxBytes());
        values.setDailyCount(request.getDailyCount());
        values.setQuotaBytes(request.getQuotaBytes());
        ImageLimitRules.check(values, imageProperties.getHardMaxBytes());
        if (values.getMaxBytes() == null && values.getGifMaxBytes() == null && values.getDailyCount() == null
                && values.getQuotaBytes() == null) {
            return removeLimit(target.getId());
        }

        Long adminId = admin == null ? null : admin.getId();
        if (this.getById(target.getId()) == null) {
            UserImageLimit row = new UserImageLimit();
            row.setUserId(target.getId());
            row.setMaxBytes(values.getMaxBytes());
            row.setGifMaxBytes(values.getGifMaxBytes());
            row.setDailyCount(values.getDailyCount());
            row.setQuotaBytes(values.getQuotaBytes());
            row.setUpdatedBy(adminId);
            ThrowUtils.throwIf(!this.save(row), ErrorCode.OPERATION_ERROR, "保存失败");
            return true;
        }
        // 每一项都写：改回默认的项要写成 null（按 id 更新会跳过为空的字段）
        boolean updated = this.update(new UpdateWrapper<UserImageLimit>()
                .eq("userId", target.getId())
                .set("maxBytes", values.getMaxBytes())
                .set("gifMaxBytes", values.getGifMaxBytes())
                .set("dailyCount", values.getDailyCount())
                .set("quotaBytes", values.getQuotaBytes())
                .set("updatedBy", adminId));
        ThrowUtils.throwIf(!updated, ErrorCode.OPERATION_ERROR, "保存失败");
        return true;
    }

    @Override
    public boolean removeLimit(long userId) {
        this.removeById(userId);
        return true;
    }
}
