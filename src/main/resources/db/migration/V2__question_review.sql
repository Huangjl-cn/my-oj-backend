-- 题目审核：普通用户发的题先待审核，管理员通过后才进题库。已有的题都算已通过（默认值 1）
alter table question
    add column reviewStatus  tinyint  default 1 not null comment '审核状态：0 待审核 / 1 已通过 / 2 未通过' after acceptedNum,
    add column reviewMessage varchar(512)       null comment '没通过的理由' after reviewStatus,
    add column reviewerId    bigint             null comment '审核人 id' after reviewMessage,
    add column reviewTime    datetime           null comment '审核时间' after reviewerId,
    add index idx_review_status (reviewStatus);
