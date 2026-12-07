package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 笔记、题单分享给了谁
 */
@Data
@Schema(description = "分享给了谁")
public class ShareRecipientVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long userId;

    private String userName;

    private String userAvatar;

    @Schema(description = "我给他的备注")
    private String remark;

    @Schema(description = "分享时间")
    private Date shareTime;
}
