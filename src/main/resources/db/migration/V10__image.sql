-- 用户上传的图片：文件存在 OSS（开发环境存在本机目录），这里记谁传的、放在哪、多大。
-- objectKey 形如 check/note/2026/12/<32 位随机>.webp：第一段 pub 读取不检查 / check 读取要检查，第二段是用途，再是年、月
create table if not exists image
(
    id          bigint auto_increment comment 'id' primary key,
    objectKey   varchar(128)                       not null comment '存储里的文件名，页面上的地址是 /img/ 加它',
    userId      bigint                             not null comment '上传的人',
    purpose     varchar(16)                        not null comment '用途：question 题目 / note 笔记 / avatar 头像',
    contentType varchar(32)                        not null comment 'image/png、image/jpeg、image/gif、image/webp',
    size        int                                not null comment '字节数',
    width       int                                not null comment '宽（像素）',
    height      int                                not null comment '高（像素）',
    createTime  datetime default CURRENT_TIMESTAMP not null comment '上传时间',
    updateTime  datetime default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    isDelete    tinyint  default 0                 not null comment '文件已从存储里删掉',
    unique key uk_objectKey (objectKey),
    index idx_user_time (userId, createTime),
    index idx_time (createTime)
) comment '上传的图片' collate = utf8mb4_unicode_ci;

-- 哪张图被哪篇内容用着：保存题目、笔记时按正文里的图片地址重写。没有任何一行引用、又上传超过几天的图由清理任务删掉
create table if not exists image_ref
(
    id         bigint auto_increment comment 'id' primary key,
    imageId    bigint                             not null comment '图片 id',
    refType    varchar(16)                        not null comment '内容类型：question 题目 / note 笔记 / avatar 头像',
    refId      bigint                             not null comment '题目 id / 笔记 id / 用户 id',
    createTime datetime default CURRENT_TIMESTAMP not null comment '创建时间',
    unique key uk_image_ref (imageId, refType, refId),
    index idx_ref (refType, refId)
) comment '图片被哪些内容引用' collate = utf8mb4_unicode_ci;

-- 管理员在网站上改的系统设置，一组设置一行，值是 JSON（比如 image.limits 是图片上传限额）。没有这一行时用代码里的默认值
create table if not exists system_setting
(
    settingKey   varchar(64)                        not null comment '设置名' primary key,
    settingValue varchar(2048)                      not null comment '设置值（JSON）',
    updatedBy    bigint                             null comment '最后改的管理员',
    updateTime   datetime default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间'
) comment '系统设置' collate = utf8mb4_unicode_ci;

-- 清理没人用的图片的每一次运行（每天定时的和管理员手动的），给管理员在「图片管理」里看
create table if not exists image_cleanup_run
(
    id           bigint auto_increment comment 'id' primary key,
    triggerType  varchar(16)                        not null comment 'schedule 每天定时 / manual 管理员手动',
    operatorId   bigint                             null comment '手动清理的管理员',
    status       varchar(16)                        not null comment 'running 进行中 / done 完成 / failed 出错',
    deletedCount int      default 0                 not null comment '删了几张',
    freedBytes   bigint   default 0                 not null comment '腾出多少字节',
    failedCount  int      default 0                 not null comment '删失败的张数（下次再删）',
    moreLeft     tinyint  default 0                 not null comment '一次没删完，剩下的下次删',
    message      varchar(512)                       null comment '出错的原因',
    startTime    datetime default CURRENT_TIMESTAMP not null comment '开始时间',
    endTime      datetime                           null comment '结束时间',
    index idx_startTime (startTime)
) comment '图片清理记录' collate = utf8mb4_unicode_ci;
