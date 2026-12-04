package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 我的图片空间和今天还能传几张
 */
@Data
@Schema(description = "我的图片用量和限额")
public class ImageUsageVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "管理员：不限张数和空间（单张仍受 hardMaxBytes 限制）")
    private Boolean unlimited;

    @Schema(description = "正在被内容用着的图片一共多少字节")
    private Long usedBytes;

    @Schema(description = "空间上限（字节）；unlimited 时为 null")
    private Long quotaBytes;

    @Schema(description = "今天传了几张")
    private Long todayCount;

    @Schema(description = "每天最多几张；unlimited 时为 null")
    private Integer dailyCount;

    @Schema(description = "单张最大字节数（GIF 以外）")
    private Long maxBytes;

    @Schema(description = "单张 GIF 最大字节数")
    private Long gifMaxBytes;

    @Schema(description = "系统上限：任何人单张都不能超过")
    private Long hardMaxBytes;
}
