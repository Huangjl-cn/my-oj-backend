-- 阶段 3：提交表的索引改成覆盖索引（规则见 AGENTS.md「提交归档与统计」）
--
-- 查询都带 isDelete = 0（实体有逻辑删除），V21 的索引里没有它，命中的每一行都要回表读整行（带着代码，1～4 KB）。
-- 把 isDelete 和查询要用的列都放进索引，击败率、按题目看、公开提交的计数和排序、日历和学习统计只读索引。
-- 提交不会被删（没有删除入口），isDelete 永远是 0，放在等值条件里不影响范围扫描。
alter table question_submit
    -- 击败率（同题同语言通过的，用时、内存的计数）；按题目看（每题最近一次、最好成绩）；公开提交的计数、按用时内存排序
    drop index idx_question_language_time,
    drop index idx_question_language_memory,
    add index idx_question_result (questionId, language, accepted, isDelete, timeMs, memoryKb),
    -- 一个人的提交：日历、提交总数、几点做题（createTime）、按语言（language、accepted、questionId）、结果分布（verdict）、
    -- 我的提交按时间翻页
    drop index idx_user_time,
    add index idx_user_stats (userId, isDelete, createTime, accepted, verdict, language, questionId),
    -- 已经是上面两个索引的前缀
    drop index idx_postId,
    drop index idx_userId;
