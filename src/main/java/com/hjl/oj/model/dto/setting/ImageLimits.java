package com.hjl.oj.model.dto.setting;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 普通用户的图片上传限额，管理员在「系统设置」里改，改完立刻生效；管理员自己不受限额（单张仍受 10MB 的系统上限）。
 * 也是系统设置 image.limits 存的 JSON
 */
@Data
@Schema(description = "图片上传限额（普通用户）")
public class ImageLimits implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "单张图片最大字节数（GIF 以外），不超过系统上限 10MB")
    private Long maxBytes;

    @Schema(description = "单张 GIF 最大字节数，不超过系统上限 10MB")
    private Long gifMaxBytes;

    @Schema(description = "每人每天最多上传几张；0 = 不让普通用户上传")
    private Integer dailyCount;

    @Schema(description = "每人图片空间（字节），只算正在被内容用着的图；0 = 不让普通用户上传")
    private Long quotaBytes;

    /**
     * 默认值：单张 2MB、GIF 3MB、每天 50 张、空间 200MB
     */
    public static ImageLimits defaults() {
        ImageLimits limits = new ImageLimits();
        limits.setMaxBytes(2L * 1024 * 1024);
        limits.setGifMaxBytes(3L * 1024 * 1024);
        limits.setDailyCount(50);
        limits.setQuotaBytes(200L * 1024 * 1024);
        return limits;
    }
}
