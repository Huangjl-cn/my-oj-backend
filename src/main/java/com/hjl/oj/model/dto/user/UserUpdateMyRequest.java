package com.hjl.oj.model.dto.user;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 用户更新个人信息请求
 */
@Data
public class UserUpdateMyRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
    /**
     * 用户昵称
     */
    private String userName;
    /**
     * 用户头像
     */
    private String userAvatar;
    /**
     * 简介
     */
    private String userProfile;

    /**
     * 谁能给我发消息：all 所有人 / friends 只有好友；为空不改
     */
    private String messagePermission;

    /**
     * 主页显示做题记录；为空不改
     */
    private Boolean showSolved;

    /**
     * 显示我的在线状态（关了也看不到好友的）；为空不改
     */
    private Boolean showOnline;
}