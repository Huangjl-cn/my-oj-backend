package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 用户要的帮助超出了当前档位：建议调到哪一档。前端据此在回答下面放「调到这一档」的按钮。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "建议调到的档位")
public class LevelSuggestionVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "档位 1-3（3 是看答案）")
    private Integer level;

    @Schema(description = "档位名，如「手把手」")
    private String title;

    @Schema(description = "要做的事，几个字，如「写解题逻辑」")
    private String reason;
}
