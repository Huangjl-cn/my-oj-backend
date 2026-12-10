-- 派发判题的次数：领取（待判题 → 判题中）时加一。沙箱没给出结果时提交退回排队、判题卡死被回收时也会再派一次，
-- 到 judge.queue.max-attempts 次还不行就判系统错误，不再无限重判（见 JudgeTaskDispatcher）。
-- MySQL 8 加带默认值的列是 INSTANT 的，不重建表；切回旧版本时旧代码不认这一列，照常能跑。
alter table question_submit
    add column judgeAttempts int not null default 0 comment '派发判题的次数' after status;
