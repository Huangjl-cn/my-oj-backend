package com.hjl.oj.model.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 已登录用户视图（脱敏）
 **/
@Data
public class LoginUserVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
    /**
     * 用户 id
     */
    private Long id;
    /**
     * 用户账号
     */
    private String userAccount;
    /**
     * 用户昵称
     */
    private String userName;
    /**
     * 用户头像
     */
    private String userAvatar;
    /**
     * 用户简介
     */
    private String userProfile;
    /**
     * 用户角色：user/admin/ban
     */
    private String userRole;

    /**
     * 谁能给我发消息：all 所有人 / friends 只有好友
     */
    private String messagePermission;

    /**
     * 主页显示做题记录
     */
    private Boolean showSolved;

    /**
     * 显示我的在线状态（关了也看不到好友的）
     */
    private Boolean showOnline;

    /**
     * 绑定的邮箱（找回密码用）；为空是没绑
     */
    private String email;

    /**
     * 上一次登录（不是这一次）的时间和 IP，让本人看看有没有别人登过；第一次登录为空
     */
    private Date lastLoginTime;

    private String lastLoginIp;

    /**
     * 创建时间
     */
    private Date createTime;
    /**
     * 更新时间
     */
    private Date updateTime;
}
