package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 一页通知，带未读数和「通知」是不是标为完成了
 */
@Data
@Schema(description = "一页通知")
public class NotificationListVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "新的在前")
    private List<NotificationVO> records;

    @Schema(description = "还有更早的")
    private Boolean hasMore;

    @Schema(description = "没读的条数")
    private Integer unread;

    @Schema(description = "「通知」标为完成了（之后没有新通知）：不在消息列表里，在「已完成」里")
    private Boolean done;
}
