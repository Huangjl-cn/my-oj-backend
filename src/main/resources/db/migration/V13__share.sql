-- 分享：聊天里的卡片消息（题目、题解、提交、笔记、题单、战绩），笔记和题单给好友开只读。规则见 AGENTS.md「分享」

-- 卡片消息：type = card，卡片类型和指向的对象；cardData 是分享时的快照（标题等，对象没了时还能显示；战绩的数字）
alter table chat_message
    add column cardType varchar(16) null comment '卡片类型：question / solution / submission / note / list / stats；不是卡片为空',
    add column cardId   bigint      null comment '卡片指向的对象 id（战绩为空）',
    add column cardData text        null comment '分享时的快照（JSON）';

-- 笔记、题单分享给了谁：对方能看（只读），删好友、删内容、收回时去掉
create table if not exists content_share
(
    id           bigint                             not null comment 'id' primary key,
    resourceType varchar(16)                        not null comment 'note / list',
    resourceId   bigint                             not null comment '笔记或题单 id',
    ownerId      bigint                             not null comment '作者',
    userId       bigint                             not null comment '分享给谁',
    createTime   datetime default CURRENT_TIMESTAMP not null comment '分享时间',
    unique key uk_share (resourceType, resourceId, userId),
    index idx_user (userId, resourceType),
    index idx_owner (ownerId)
) comment '笔记、题单分享给了谁（只读）' collate = utf8mb4_unicode_ci;
