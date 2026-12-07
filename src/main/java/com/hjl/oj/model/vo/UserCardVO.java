package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 用户卡片：点头像、名字时弹出的，带和我的关系（不含账号）
 */
@Data
@Schema(description = "用户卡片")
public class UserCardVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "用户 id")
    private Long id;

    @Schema(description = "昵称")
    private String userName;

    @Schema(description = "头像")
    private String userAvatar;

    @Schema(description = "简介")
    private String userProfile;

    @Schema(description = "角色")
    private String userRole;

    @Schema(description = "通过的题数（题库里的题）")
    private Long solvedCount;

    @Schema(description = "是我自己")
    private Boolean self;

    @Schema(description = "是好友")
    private Boolean friend;

    @Schema(description = "我给他的备注")
    private String remark;

    @Schema(description = "我拉黑了他")
    private Boolean blocked;

    @Schema(description = "我已经申请加他、他还没处理")
    private Boolean requestSent;

    @Schema(description = "他发给我的、待处理的好友申请 id")
    private Long requestId;
}
