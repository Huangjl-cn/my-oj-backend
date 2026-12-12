-- 用例输入的指纹：判题时交给沙箱的标准输入（input 加末尾换行）的 SHA-256。沙箱按它缓存用例输入，
-- 判题请求只带指纹，不再每次把整道题的输入（最多 16MB）发过去（见 docs/sandbox-contract.md 的 v2 接口）。
-- 用生成列：每次写 input 时由 MySQL 算好，不会和内容对不上（对不上的话沙箱会拿缓存里的旧输入去跑）。
-- 加列时已有的行一起算好。旧版本的后端不读这一列，切回去照常能跑。
alter table question_judge_case
    add column stdinHash char(64)
        generated always as (sha2(concat(input, char(10 using utf8mb4)), 256)) stored
        comment '判题时的标准输入（input 加末尾换行）的 SHA-256，MySQL 自动算' after input;
