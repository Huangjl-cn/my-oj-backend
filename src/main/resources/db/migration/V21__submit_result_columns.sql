-- 阶段 3：提交表的查询走索引（规则见 AGENTS.md「提交归档与统计」）

-- 判题结果存成真列。以前只在 judgeInfo 这段 JSON 里，排序、统计、击败率都靠 JSON_EXTRACT，走不了索引。
-- 判完时随状态一起写（SubmitResult：通过的规则和 JudgeResultEnum 一样，结果分类和 VerdictClassifier 一样），
-- 已有的提交由 V22 回填。排队、判题中的都是 null
alter table question_submit
    add column accepted tinyint     null comment '是否通过：1 通过 / 0 没通过；还没判完是 null' after status,
    add column timeMs   int         null comment '用时（毫秒，CPU 时间）；判题失败的没有' after accepted,
    add column memoryKb int         null comment '内存峰值（KB）；判题失败的没有' after timeMs,
    add column verdict  varchar(32) null comment '结果分类（Verdict 的名字：ACCEPTED、WRONG_ANSWER……）' after memoryKb,
    -- 击败率：同题同语言的通过提交里，用时、内存不比这次少的有几个（两个都是索引范围计数）
    add index idx_question_language_time (questionId, language, accepted, timeMs),
    add index idx_question_language_memory (questionId, language, accepted, memoryKb),
    -- 日历、学习统计：一个人一段时间里的提交
    add index idx_user_time (userId, createTime);

-- 每人每题的状态：通过过没有、第一次通过是哪次提交、第几次才过。只记判完的（排队、判题中的照旧查提交表），
-- 判完时和提交的状态在同一个事务里更新；已有的由 V22 回填。做题进度、通过数、学习统计以后改查它，
-- 不用再扫这个人的全部提交
create table if not exists user_question_status
(
    userId            bigint                             not null comment '用户',
    questionId        bigint                             not null comment '题目',
    accepted          tinyint  default 0                 not null comment '通过过没有',
    firstAcceptedId   bigint                             null comment '第一次通过的提交',
    firstAcceptedTime datetime                           null comment '第一次通过的提交是什么时候交的',
    attemptsToAccept  int                                null comment '第一次通过是这道题的第几次提交（按提交先后，含那次）',
    createTime        datetime default CURRENT_TIMESTAMP not null comment '第一次判完',
    updateTime        datetime default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    primary key (userId, questionId)
) comment '每人每题的状态' collate = utf8mb4_unicode_ci;

-- 聊天的「分享过的」：一个会话里的卡片按 id 倒序翻页（M6），以前在长会话里逐行过滤
alter table chat_message
    add index idx_conversation_type (conversationId, type, id);
