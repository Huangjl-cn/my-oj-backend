-- 判题用例单独存一张表：一行一个用例，输入和预期输出都存原文（大用例可到几 MB）。
-- 题目表的 judgeCase 以后只存输入参数定义和输出类型；已有用例由 V7 搬过来。
create table if not exists question_judge_case
(
    id             bigint auto_increment comment 'id' primary key,
    questionId     bigint                                not null comment '题目 id',
    sortOrder      int                                   not null comment '在题目里的顺序，从 0 开始',
    input          mediumtext                            not null comment '程序的标准输入：一行一个参数，每个值是 JSON',
    expectedOutput mediumtext                            not null comment '预期输出（一个 JSON 值）',
    inputSource    varchar(16) default 'manual'          not null comment '输入来源：manual / upload',
    outputSource   varchar(16) default 'manual'          not null comment '预期输出来源：manual / upload / standard',
    verified       tinyint     default 0                 not null comment '是否和标程核对一致',
    createTime     datetime    default CURRENT_TIMESTAMP not null comment '创建时间',
    updateTime     datetime    default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    index idx_question_order (questionId, sortOrder)
) comment '判题用例' collate = utf8mb4_unicode_ci;

-- 标程：用来生成和校验预期输出，不给做题的人看
alter table question
    add column standardLanguage varchar(32) null comment '标程的语言' after judgeCase,
    add column standardCode     mediumtext  null comment '标程代码' after standardLanguage;
