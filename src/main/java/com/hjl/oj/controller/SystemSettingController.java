package com.hjl.oj.controller;

import com.hjl.oj.annotation.AuthCheck;
import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.ResultUtils;
import com.hjl.oj.constant.UserConstant;
import com.hjl.oj.model.dto.setting.ImageLimits;
import com.hjl.oj.service.SystemSettingService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 系统设置（管理员）：改了立刻生效，不用改代码或重启
 */
@RestController
@RequestMapping("/setting")
public class SystemSettingController {

    @Resource
    private SystemSettingService systemSettingService;

    @Resource
    private UserService userService;

    /**
     * 普通用户的图片上传限额
     */
    @GetMapping("/image-limits")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<ImageLimits> getImageLimits() {
        return ResultUtils.success(systemSettingService.getImageLimits());
    }

    /**
     * 改图片上传限额；没传的项不变
     */
    @PostMapping("/image-limits/update")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<ImageLimits> updateImageLimits(@RequestBody ImageLimits limits, HttpServletRequest request) {
        return ResultUtils.success(systemSettingService.updateImageLimits(limits, userService.getLoginUser(request)));
    }
}
