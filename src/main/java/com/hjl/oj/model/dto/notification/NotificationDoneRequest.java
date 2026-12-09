package com.hjl.oj.model.dto.notification;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 把「通知」标为完成（从消息列表里收起来），或者移回列表
 */
@Data
@Schema(description = "通知标为完成")
public class NotificationDoneRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "true 标为完成 / false 移回消息列表")
    private Boolean done;
}
