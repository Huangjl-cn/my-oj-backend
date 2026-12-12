package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 流式回答结束时的 done 事件
 */
@Data
public class CompanionStreamDoneVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "陪练这条回答的消息 id")
    private Long messageId;

    @Schema(description = "回答后的提示档位（看答案后为 3）")
    private Integer hintLevel;

    @Schema(description = "这条回答按哪一档给的：提示是给提示时的档位，看答案是 3，聊天为 null")
    private Integer messageLevel;

    private ContextUsageVO contextUsage;

    @Schema(description = "本轮回答前是否自动整理过记忆")
    private Boolean compacted;

    @Schema(description = "用户要的超出了当前档位：建议调到哪一档，没有为 null")
    private LevelSuggestionVO levelSuggestion;
}
