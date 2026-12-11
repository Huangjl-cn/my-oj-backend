package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 聊天里的一张图
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "聊天里的图片")
public class ChatImageVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "地址（/img/check/chat/…）；过期了为空")
    private String url;

    @Schema(description = "宽（像素），页面先按它留好位置")
    private Integer width;

    @Schema(description = "高（像素）")
    private Integer height;

    @Schema(description = "过期了（发出超过 30 天），显示「图片已过期」")
    private Boolean expired;
}
