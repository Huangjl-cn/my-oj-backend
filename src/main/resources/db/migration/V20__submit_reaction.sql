-- 提交后点评：判完题鸭鸭看结果说一句（用用户自己的 Key）。默认开；关了就不调用模型，也不在对话里留记录
alter table user_ai_setting
    add column submitReaction tinyint default 1 not null comment '提交后点评：1 开 / 0 关' after thinkingEffort;
