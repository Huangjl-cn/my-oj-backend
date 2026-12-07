package com.hjl.oj.model.dto.image;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 给某个人单独设图片上传限额。每一项为空就用默认限额，全部为空等于恢复默认
 */
@Data
@Schema(description = "某个人的图片上传限额，为空的项用默认限额")
public class UserImageLimitRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "用户 id")
    private Long userId;

    @Schema(description = "单张图片最大字节数（GIF 以外）")
    private Long maxBytes;

    @Schema(description = "单张 GIF 最大字节数")
    private Long gifMaxBytes;

    @Schema(description = "每天最多上传几张；0 = 不让这个人上传")
    private Integer dailyCount;

    @Schema(description = "图片空间（字节）；0 = 不让这个人上传")
    private Long quotaBytes;
}
