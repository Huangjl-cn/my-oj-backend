-- 聊天第三阶段：表情回应、OJ 表情、举报和管理员处理、个人主页。规则见 AGENTS.md「好友和聊天」「举报」「个人主页」

-- OJ 表情是 type = sticker 的消息，content 是表情的标识（ChatStickers）；管理员删掉的消息同时记为撤回
alter table chat_message
    add column removed tinyint default 0 not null comment '管理员因举报删掉（同时 recalled = 1）';

-- 表情回应：每人对一条消息只留一个
create table if not exists chat_reaction
(
    id             bigint                             not null comment 'id' primary key,
    conversationId bigint                             not null comment '会话',
    messageId      bigint                             not null comment '回应的消息',
    userId         bigint                             not null comment '谁回应的',
    emoji          varchar(32)                        not null comment '表情',
    createTime     datetime default CURRENT_TIMESTAMP not null comment '回应时间',
    unique key uk_message_user (messageId, userId)
) comment '聊天消息的表情回应' collate = utf8mb4_unicode_ci;

-- 举报：一条消息，或者一个人的资料（昵称、头像、简介）
create table if not exists chat_report
(
    id             bigint                             not null comment 'id' primary key,
    reporterId     bigint                             not null comment '举报人',
    targetType     varchar(16)                        not null comment 'message 消息 / user 资料',
    targetUserId   bigint                             not null comment '被举报的人',
    messageId      bigint                             null comment '被举报的消息（举报资料时为空）',
    conversationId bigint                             null comment '消息所在的会话',
    reason         varchar(16)                        not null comment 'harass 骚扰 / ad 广告 / improper 不当内容 / other 其他',
    detail         varchar(200)                       null comment '补充说明',
    snapshot       text                               null comment '举报时的内容（JSON），对方之后撤回、改资料也看得到',
    status         tinyint  default 0                 not null comment '0 待处理 / 1 已处理 / 2 驳回',
    result         varchar(64)                        null comment '怎么处理的：delete、clear、mute、ban，逗号分隔；驳回是 reject',
    handlerId      bigint                             null comment '处理的管理员',
    handleTime     datetime                           null comment '处理时间',
    createTime     datetime default CURRENT_TIMESTAMP not null comment '举报时间',
    unique key uk_reporter_message (reporterId, messageId),
    index idx_status (status, id),
    index idx_target (targetUserId, status),
    index idx_reporter (reporterId, createTime)
) comment '举报' collate = utf8mb4_unicode_ci;

-- 禁止私信到什么时候（管理员处理举报时设）；主页显示不显示做题记录
alter table user
    add column chatBanUntil datetime         null comment '禁止私信到什么时候',
    add column showSolved   tinyint default 1 not null comment '主页显示做题记录';
