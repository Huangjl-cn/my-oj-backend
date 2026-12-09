-- 压测库的数据：从开发库 oj_db 复制一道题（题目、用例、初始代码），建 100 个压测用户（lt001～lt100，密码 12345678）。
-- 先让后端连着空的 oj_lt 启动一次（Flyway 建表、dev 配置插入 admin），再执行：
--   mysql -uroot -p oj_lt -e "SET @question_id = 题目id; SOURCE tools/loadtest/seed.sql;"
-- 两个库要在同一个迁移版本（oj_db 也用当前代码的后端启动过）。

insert into question select * from oj_db.question where id = @question_id;
insert into question_judge_case select * from oj_db.question_judge_case where questionId = @question_id;
insert into question_starter_code select * from oj_db.question_starter_code where questionId = @question_id;
update question set userId = (select id from (select id from user where userAccount = 'admin') a) where id = @question_id;

-- 和 dev 的 admin 一样是老的 MD5 摘要（12345678），第一次登录时换成 BCrypt
insert into user (userAccount, userPassword, userName, userRole)
with recursive n(i) as (select 1 union all select i + 1 from n where i < 100)
select concat('lt', lpad(i, 3, '0')), '8c03c9839cb10c023d7ea362e4b42f69', concat('压测', i), 'user' from n;

