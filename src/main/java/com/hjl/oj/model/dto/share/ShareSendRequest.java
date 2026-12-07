package com.hjl.oj.model.dto.share;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 分享给几个人。附言是聊天内容，不进日志
 */
@Data
@Schema(description = "分享")
public class ShareSendRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "question 题目 / solution 题解 / submission 提交 / note 笔记 / list 题单 / stats 战绩")
    private String type;

    @Schema(description = "题目、提交、笔记、题单的 id；题解填题目 id；战绩不填")
    private Long id;

    @Schema(description = "发给谁，最多 20 个")
    private List<Long> userIds;

    @Schema(description = "附言，可以不填")
    @ToString.Exclude
    private String message;
}
