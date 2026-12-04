package com.hjl.oj.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.hjl.oj.model.dto.setting.ImageLimits;
import com.hjl.oj.model.entity.SystemSetting;
import com.hjl.oj.model.entity.User;

/**
 * 管理员在网站上改的系统设置。读的时候用内存里的一份，改了立刻生效（单实例部署）
 */
public interface SystemSettingService extends IService<SystemSetting> {

    String IMAGE_LIMITS = "image.limits";

    /**
     * 普通用户的图片上传限额；没配过就是默认值
     */
    ImageLimits getImageLimits();

    /**
     * 改图片上传限额（管理员）；没传的项不变
     */
    ImageLimits updateImageLimits(ImageLimits request, User admin);
}
