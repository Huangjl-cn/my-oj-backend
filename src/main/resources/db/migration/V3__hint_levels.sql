-- 提示档位从 6 档（0-5）改成 4 档：0 不插手 / 1 搭把手 / 2 手把手 / 3 看答案
-- 会话：旧的 0 几乎都是默认值，和 1、2 一起归到新的默认档「搭把手」；3、4 → 手把手；5 → 看答案
update companion_session
set hintLevel  = case
                     when hintLevel <= 2 then 1
                     when hintLevel <= 4 then 2
                     else 3
    end,
    updateTime = updateTime;

alter table companion_session
    modify column hintLevel tinyint default 1 not null comment '提示档位：0 不插手 / 1 搭把手 / 2 手把手 / 3 看过答案';

-- 消息：记的是当时按哪一档给的，按原意换算
update companion_message
set hintLevel = case
                    when hintLevel = 0 then 0
                    when hintLevel <= 2 then 1
                    when hintLevel <= 4 then 2
                    else 3
    end
where hintLevel is not null;

alter table companion_message
    modify column hintLevel tinyint null comment '提示档位（提示、解法）：0 不插手 / 1 搭把手 / 2 手把手 / 3 看答案';
