package com.hjl.oj.model.vo;

import com.hjl.oj.companion.edit.CodeEditProposal;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 一条分级提示
 */
@Data
public class CompanionHintVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long messageId;

    @Schema(description = "这条提示按哪一档给的")
    private Integer hintLevel;

    @Schema(description = "这一档的名字，如「搭把手」")
    private String stepTitle;

    private String message;

    @Schema(description = "这条提示的思考过程，没开思考时为 null")
    private String thinking;

    @Schema(description = "代码修改建议，没有为 null")
    private CodeEditProposal codeEdits;

    private ContextUsageVO contextUsage;

    @Schema(description = "这一档能说的都说过了：建议调到下一档，没有为 null")
    private LevelSuggestionVO levelSuggestion;
}
