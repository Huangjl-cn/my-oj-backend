-- 通知和会话「完成」。规则见 AGENTS.md「通知」「好友和聊天」

-- 通知：举报、题目反馈、题目审核的结果发给当事人。文字由页面按 type + result 拼，这里只存发通知时的快照
create table if not exists notification
(
    id         bigint                             not null comment 'id（雪花 id，按 id 排就是时间顺序）' primary key,
    userId     bigint                             not null comment '发给谁',
    type       varchar(16)                        not null comment 'feedback 题目反馈 / report 举报 / review 题目审核',
    result     varchar(16)                        not null comment '反馈 fixed、declined；举报 handled、rejected；审核 approved、rejected、removed（通过后又驳回）',
    refId      bigint                             not null comment '反馈、举报、题目的 id',
    questionId bigint                             null comment '点开去哪道题（反馈、审核）',
    subType    varchar(16)                        null comment '反馈的类型（statement 等）；举报的是 message 还是 user',
    title      varchar(512)                       null comment '发通知时的题目名、被举报人的名字',
    content    varchar(256)                       null comment '管理员的回复、没通过的理由',
    createTime datetime default CURRENT_TIMESTAMP not null comment '时间',
    index idx_user_id (userId, id)
) comment '通知' collate = utf8mb4_unicode_ci;

-- 每人一行：读到哪条；标为完成时最新的一条（之后来了新通知就不算完成）
create table if not exists notification_state
(
    userId bigint           not null comment '我' primary key,
    readId bigint default 0 not null comment '读到哪条通知',
    doneId bigint default 0 not null comment '标为完成时最新的一条通知；有比它新的就回到消息列表'
) comment '通知的已读和完成' collate = utf8mb4_unicode_ci;

-- 会话标为完成（像飞书）：记下当时的最后一条消息，来了新消息就回到列表
alter table chat_member
    add column doneId bigint default 0 not null comment '标为完成时的最后一条消息；有更新的消息就回到列表';
