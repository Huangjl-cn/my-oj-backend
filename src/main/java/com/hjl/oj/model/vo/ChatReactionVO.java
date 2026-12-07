package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 一个人对一条消息的表情回应
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "表情回应")
public class ChatReactionVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "谁回应的")
    private Long userId;

    @Schema(description = "表情")
    private String emoji;
}
