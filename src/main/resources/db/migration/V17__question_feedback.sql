-- 题目反馈：做题的人说这道题哪里有问题，可以带截图，管理员处理后回一句。规则见 AGENTS.md「题目反馈」
create table if not exists question_feedback
(
    id         bigint                             not null comment 'id' primary key,
    questionId bigint                             not null comment '反馈的题目',
    userId     bigint                             not null comment '谁反馈的',
    type       varchar(16)                        not null comment 'statement 题面 / case 用例 / starter 初始代码 / solution 题解 / other 其他',
    content    varchar(1000)                      not null comment '哪里有问题',
    images     text                               null comment '截图地址（JSON 数组，最多 3 张，/img/check/feedback/…）',
    language   varchar(32)                        null comment '反馈时编辑器里的语言',
    status     tinyint  default 0                 not null comment '0 待处理 / 1 已修复 / 2 不用改',
    reply      varchar(200)                       null comment '管理员的回复',
    handlerId  bigint                             null comment '处理的管理员',
    handleTime datetime                           null comment '处理时间',
    createTime datetime default CURRENT_TIMESTAMP not null comment '反馈时间',
    index idx_status (status, id),
    index idx_question (questionId, status),
    index idx_user (userId, createTime)
) comment '题目反馈' collate = utf8mb4_unicode_ci;
