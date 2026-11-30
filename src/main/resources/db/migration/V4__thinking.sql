-- 思考强度：用户在输入框下面选，聊天、提示、压缩上下文都按它来；默认 low
alter table user_ai_setting
    add column thinkingEffort varchar(16) default 'low' not null comment '思考强度：none 不思考 / low / high / max' after hintMode;

-- 鸭鸭每条回答的思考过程，在聊天面板里展示
alter table companion_message
    add column thinking mediumtext null comment '思考过程' after content;
