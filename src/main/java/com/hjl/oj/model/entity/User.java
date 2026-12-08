package com.hjl.oj.model.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 用户
 */
@TableName(value = "user")
@Data
public class User implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;
    /**
     * id
     */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    /**
     * 用户账号
     */
    private String userAccount;
    /**
     * 用户密码
     */
    @ToString.Exclude
    private String userPassword;
    /**
     * 开放平台id
     */
    private String unionId;
    /**
     * 公众号openId
     */
    private String mpOpenId;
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
     * 绑定的邮箱（小写），找回密码用；老账号可能为空
     */
    private String email;
    /**
     * 用户角色：user/admin/ban
     */
    private String userRole;
    /**
     * 谁能给我发消息：all 所有人（陌生人可以先发一条）/ friends 只有好友（MessagePermissionEnum）
     */
    private String messagePermission;

    /**
     * 禁止私信到什么时候（管理员处理举报时设）；为空或已过就不限
     */
    private Date chatBanUntil;

    /**
     * 主页显示做题记录：1 显示 / 0 只显示资料、通过数和出的题
     */
    private Integer showSolved;

    /**
     * 最近一次登录的时间和 IP；注册时的 IP（只有管理员看）
     */
    private Date lastLoginTime;

    private String lastLoginIp;

    private String registerIp;

    /**
     * 最近一次在网站上的时间（推送连接上线、下线时写），好友只看到粗略的「今天 / N 天前」
     */
    private Date lastSeenTime;

    /**
     * 显示我的在线状态：1 显示 / 0 不显示（也看不到别人的）
     */
    private Integer showOnline;
    /**
     * 创建时间
     */
    private Date createTime;
    /**
     * 更新时间
     */
    private Date updateTime;
    /**
     * 是否删除
     */
    @TableLogic
    private Integer isDelete;
}