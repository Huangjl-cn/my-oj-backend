-- 开发用管理员 admin / 12345678：只在 dev 环境执行（application-dev.yml 的 spring.flyway.locations），
-- 线上和全新服务器都不会有这个账号。只在 user 表为空（全新的库）时插入，删掉或改名后不会再冒出来。
insert into user (userAccount, userPassword, userName, userRole)
select 'admin', '8c03c9839cb10c023d7ea362e4b42f69', 'admin', 'admin'
from dual
where not exists (select 1 from user);
