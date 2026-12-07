-- 管理员给某个人单独设的图片上传限额。每一项为空就用「图片管理」里的默认限额（system_setting 的 image.limits）
create table if not exists user_image_limit
(
    userId      bigint                             not null comment '用户 id' primary key,
    maxBytes    bigint                             null comment '单张图片最大字节数（GIF 以外）',
    gifMaxBytes bigint                             null comment '单张 GIF 最大字节数',
    dailyCount  int                                null comment '每天最多上传几张；0 = 不让这个人上传',
    quotaBytes  bigint                             null comment '图片空间（字节）；0 = 不让这个人上传',
    updatedBy   bigint                             null comment '最后改的管理员',
    createTime  datetime default CURRENT_TIMESTAMP not null comment '创建时间',
    updateTime  datetime default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间'
) comment '单个用户的图片上传限额' collate = utf8mb4_unicode_ci;
