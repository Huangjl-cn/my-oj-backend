-- 在线状态：好友之间能看到对方在不在线、最近哪天来过。规则见 AGENTS.md「在线状态」

-- lastSeenTime：最近一次在网站上的时间（上线、下线时写），只给好友看粗略的「今天 / N 天前」
-- showOnline：显示我的在线状态，关了别人看不到我、我也看不到别人
alter table user
    add column lastSeenTime datetime null comment '最近一次在网站上的时间（上线、下线时写）',
    add column showOnline   tinyint  not null default 1 comment '显示我的在线状态：1 显示 / 0 不显示，也看不到别人';

-- 还没有记录时，先用最近登录的时间
update user set lastSeenTime = lastLoginTime where lastSeenTime is null and lastLoginTime is not null;
