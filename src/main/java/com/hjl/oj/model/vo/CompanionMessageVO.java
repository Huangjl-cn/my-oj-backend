package com.hjl.oj.model.vo;

import com.hjl.oj.companion.edit.CodeEditProposal;
import com.hjl.oj.companion.note.NoteProposal;
import com.hjl.oj.model.dto.companion.CodeQuote;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 一条陪练消息（对话历史）
 */
@Data
public class CompanionMessageVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    @Schema(description = "user 用户 / assistant 陪练")
    private String role;

    @Schema(description = "chat 聊天 / hint 提示 / reaction 提交后反应 / solution 参考解法 / compaction 记忆整理")
    private String type;

    @Schema(description = "提示档位（提示、解法）")
    private Integer hintLevel;

    @Schema(description = "陪练心情（提交后反应）")
    private String mood;

    @Schema(description = "心情强度 1-3")
    private Integer moodIntensity;

    @Schema(description = "触发反应的提交 id")
    private Long submissionId;

    private String content;

    @Schema(description = "鸭鸭这条回答的思考过程，没开思考时为 null")
    private String thinking;

    @Schema(description = "用户提问时引用的代码，没有为 null")
    private CodeQuote quote;

    @Schema(description = "这条消息附带的代码修改建议，没有为 null")
    private CodeEditProposal codeEdits;

    @Schema(description = "这条消息附带的笔记提议（新建或修改），没有为 null")
    private List<NoteProposal> noteEdits;

    private Date createTime;
}
