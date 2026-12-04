package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 一次清理的记录
 */
@Data
@Schema(description = "图片清理记录")
public class ImageCleanupRunVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    @Schema(description = "schedule 每天定时 / manual 管理员手动")
    private String triggerType;

    @Schema(description = "手动清理的管理员")
    private String operatorName;

    @Schema(description = "running 进行中 / done 完成 / failed 出错 / interrupted 服务重启中断了")
    private String status;

    private Integer deletedCount;

    private Long freedBytes;

    @Schema(description = "删失败的张数，下次再删")
    private Integer failedCount;

    @Schema(description = "一次没删完，剩下的下次删")
    private Boolean moreLeft;

    @Schema(description = "出错的原因")
    private String message;

    private Date startTime;

    private Date endTime;
}
