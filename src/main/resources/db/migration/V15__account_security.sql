-- 账号安全：注册要验证邮箱、忘记密码用邮箱找回，记下登录时间和 IP。规则见 AGENTS.md「账号」

-- email：绑定的邮箱（存小写），一个邮箱只能绑一个账号；老账号为空，个人中心提示绑定。注销的账号会清掉，邮箱可以再用。
-- 密码改用 BCrypt（60 个字符，原来的列够长）；老的 MD5 摘要在下次登录成功时换掉，不用迁移数据
alter table user
    add column email         varchar(128) null comment '绑定的邮箱（小写），找回密码用' after userProfile,
    add column lastLoginTime datetime     null comment '最近一次登录的时间',
    add column lastLoginIp   varchar(64)  null comment '最近一次登录的 IP',
    add column registerIp    varchar(64)  null comment '注册时的 IP（只有管理员看）',
    add unique key uk_email (email);
