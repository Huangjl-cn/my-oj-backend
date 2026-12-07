package com.hjl.oj.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.hjl.oj.model.dto.image.UserImageLimitRequest;
import com.hjl.oj.model.dto.setting.ImageLimits;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.entity.UserImageLimit;

/**
 * 给某个人单独设的图片上传限额。没设的项用默认限额（SystemSettingService.getImageLimits）
 */
public interface UserImageLimitService extends IService<UserImageLimit> {

    /**
     * 这个人实际用的限额：单独设了的项用他自己的，其余用默认限额
     */
    ImageLimits getLimits(long userId);

    /**
     * 管理员给某个人单独设限额：为空的项用默认限额，全部为空等于恢复默认。
     * 每一项的范围和默认限额一样；管理员本来就不受限，不能给管理员设
     */
    boolean saveLimit(UserImageLimitRequest request, User admin);

    /**
     * 恢复默认限额（删掉单独设的）；用户被删时也调
     */
    boolean removeLimit(long userId);
}
