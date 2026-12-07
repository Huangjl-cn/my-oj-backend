-- 好友和聊天（一对一）。规则见 AGENTS.md「好友和聊天」

-- 好友申请。pendingKey 只在「待处理」时有值（fromUserId:toUserId），保证同一对人同时只有一条待处理的申请
create table if not exists friend_request
(
    id         bigint                             not null comment 'id' primary key,
    fromUserId bigint                             not null comment '谁申请的',
    toUserId   bigint                             not null comment '申请加谁',
    status     tinyint  default 0                 not null comment '0 待处理 / 1 已通过 / 2 已忽略 / 3 已过期',
    pendingKey varchar(64)                        null comment '待处理时为 fromUserId:toUserId，处理后清空',
    createTime datetime default CURRENT_TIMESTAMP not null comment '申请时间',
    handleTime datetime                           null comment '处理时间',
    unique key uk_pending (pendingKey),
    index idx_to_status (toUserId, status),
    index idx_from_time (fromUserId, createTime)
) comment '好友申请' collate = utf8mb4_unicode_ci;

-- 好友关系：一对好友存两行（各自的备注）
create table if not exists friendship
(
    id         bigint                             not null comment 'id' primary key,
    userId     bigint                             not null comment '我',
    friendId   bigint                             not null comment '好友',
    remark     varchar(32)                        null comment '我给好友的备注',
    createTime datetime default CURRENT_TIMESTAMP not null comment '成为好友的时间',
    unique key uk_user_friend (userId, friendId),
    index idx_friend (friendId)
) comment '好友关系' collate = utf8mb4_unicode_ci;

-- 黑名单：userId 拉黑了 blockedId
create table if not exists user_block
(
    id         bigint                             not null comment 'id' primary key,
    userId     bigint                             not null comment '谁拉黑的',
    blockedId  bigint                             not null comment '被拉黑的人',
    createTime datetime default CURRENT_TIMESTAMP not null comment '拉黑时间',
    unique key uk_user_blocked (userId, blockedId),
    index idx_blocked (blockedId)
) comment '黑名单' collate = utf8mb4_unicode_ci;

-- 一对一会话：一对人只有一个（userLow < userHigh）
create table if not exists chat_conversation
(
    id              bigint                             not null comment 'id' primary key,
    userLow         bigint                             not null comment '两个人里 id 小的',
    userHigh        bigint                             not null comment '两个人里 id 大的',
    lastMessageId   bigint                             null comment '最后一条消息',
    lastMessageTime datetime                           null comment '最后一条消息的时间',
    createTime      datetime default CURRENT_TIMESTAMP not null comment '创建时间',
    unique key uk_pair (userLow, userHigh)
) comment '一对一会话' collate = utf8mb4_unicode_ci;

-- 会话里每个人自己的状态
create table if not exists chat_member
(
    id             bigint                             not null comment 'id' primary key,
    conversationId bigint                             not null comment '会话',
    userId         bigint                             not null comment '我',
    peerId         bigint                             not null comment '对方',
    lastReadId     bigint   default 0                 not null comment '读到哪条消息',
    clearedId      bigint   default 0                 not null comment '删除会话时的最后一条消息，之前的不再显示',
    hidden         tinyint  default 0                 not null comment '1 = 不在会话列表里（删除了，或对方打开了还没发消息）；来新消息时重新出现',
    pinned         tinyint  default 0                 not null comment '置顶',
    muted          tinyint  default 0                 not null comment '免打扰',
    hasSent        tinyint  default 0                 not null comment '我在这个会话里发过消息（不是好友时用来判断能不能接着发）',
    greetTime      datetime                           null comment '不是好友时，我先打招呼的时间（每天打招呼的人数有上限）',
    createTime     datetime default CURRENT_TIMESTAMP not null comment '创建时间',
    unique key uk_conversation_user (conversationId, userId),
    index idx_user (userId, hidden),
    index idx_user_greet (userId, greetTime)
) comment '会话成员' collate = utf8mb4_unicode_ci;

-- 聊天消息。id 是雪花 id，按 id 排就是发送顺序
create table if not exists chat_message
(
    id             bigint                             not null comment 'id' primary key,
    conversationId bigint                             not null comment '会话',
    senderId       bigint                             not null comment '谁发的；系统消息也记在触发它的人名下',
    type           varchar(16) default 'text'         not null comment 'text 文字 / system 系统提示',
    content        text                               not null comment '正文；撤回后清空',
    clientId       varchar(64)                        null comment '页面生成的 id：发送重试时不重复保存',
    recalled       tinyint  default 0                 not null comment '已撤回',
    createTime     datetime default CURRENT_TIMESTAMP not null comment '发送时间',
    unique key uk_sender_client (senderId, clientId),
    index idx_conversation_id (conversationId, id)
) comment '聊天消息' collate = utf8mb4_unicode_ci;

-- 谁能给我发消息：all 所有人（陌生人可以先发一条）/ friends 只有好友
alter table user
    add column messagePermission varchar(16) default 'all' not null comment '谁能给我发消息：all / friends';
