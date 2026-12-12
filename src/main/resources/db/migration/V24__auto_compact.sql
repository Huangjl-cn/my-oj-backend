-- 自动压缩上下文：默认开，上下文到 ai.companion.compact-tokens（6.4 万 token）就整理早先的对话；
-- 关了只在快满时（窗口的 ai.companion.compact-ratio，80%）才整理，到了窗口上限模型会直接拒绝请求
alter table user_ai_setting
    add column autoCompact tinyint default 1 not null comment '自动压缩上下文：1 到 6.4 万 token 就压 / 0 快满（窗口的 80%）才压' after submitReaction;
