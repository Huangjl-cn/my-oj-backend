package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 好友列表里的一行
 */
@Data
@Schema(description = "好友")
public class FriendVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "好友的用户 id")
    private Long userId;

    @Schema(description = "昵称")
    private String userName;

    @Schema(description = "头像")
    private String userAvatar;

    @Schema(description = "简介")
    private String userProfile;

    @Schema(description = "我给他的备注")
    private String remark;

    @Schema(description = "通过的题数")
    private Long solvedCount;

    @Schema(description = "成为好友的时间")
    private Date createTime;
}
