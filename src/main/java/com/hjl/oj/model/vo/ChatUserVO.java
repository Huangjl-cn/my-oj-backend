package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 聊天和好友里显示的一个人（不含账号）
 */
@Data
@Schema(description = "聊天里的用户")
public class ChatUserVO implements Serializable {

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
}
