package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 别人发给我的、待处理的好友申请
 */
@Data
@Schema(description = "好友申请")
public class FriendRequestVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "申请 id")
    private Long id;

    @Schema(description = "谁申请的")
    private ChatUserVO user;

    @Schema(description = "申请时间")
    private Date createTime;
}
