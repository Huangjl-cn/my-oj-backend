package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 「图片管理」的概览：一共多少图、在用的、等着清理的，下次什么时候清理
 */
@Data
@Schema(description = "图片概览（管理员）")
public class ImageOverviewVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "一共几张（还在存储里的）")
    private Long totalCount;

    private Long totalBytes;

    @Schema(description = "正在被内容用着的")
    private Long inUseCount;

    private Long inUseBytes;

    @Schema(description = "没人用、已过保留期：下次清理会删")
    private Long pendingCount;

    private Long pendingBytes;

    @Schema(description = "没人用、还在保留期里（上传不到 graceDays 天）")
    private Long waitingCount;

    private Long waitingBytes;

    @Schema(description = "没人用的图上传多少天后删")
    private Integer graceDays;

    @Schema(description = "每天的定时清理开着没有")
    private Boolean cleanupEnabled;

    @Schema(description = "下次定时清理的时间；没开时为 null")
    private Date nextRunTime;

    @Schema(description = "现在正在清理")
    private Boolean running;
}
