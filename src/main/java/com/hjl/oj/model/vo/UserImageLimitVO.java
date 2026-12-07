package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 「图片管理」里单独设了限额的一个人
 */
@Data
@Schema(description = "单独设了图片上传限额的用户")
public class UserImageLimitVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long userId;

    private String userName;

    private String userAccount;

    private String userAvatar;

    @Schema(description = "单张图片最大字节数（GIF 以外）；null 用默认限额")
    private Long maxBytes;

    @Schema(description = "单张 GIF 最大字节数；null 用默认限额")
    private Long gifMaxBytes;

    @Schema(description = "每天最多上传几张；null 用默认限额")
    private Integer dailyCount;

    @Schema(description = "图片空间（字节）；null 用默认限额")
    private Long quotaBytes;

    @Schema(description = "正在被内容用着的图片一共多少字节")
    private Long usedBytes;

    private Date updateTime;
}
