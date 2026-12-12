package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 用户 AI 设置（不含完整 Key）
 */
@Data
public class AiSettingVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "AI 厂商", example = "deepseek")
    private String provider;

    @Schema(description = "是否已配置 API Key；模拟模式下恒为 true")
    private Boolean keyConfigured;

    @Schema(description = "API Key 后 4 位，未配置时为空", example = "****a1b2")
    private String keyHint;

    @Schema(description = "当前使用的模型 id")
    private String model;

    @Schema(description = "可选的模型")
    private List<AiModelOptionVO> models;

    @Schema(description = "提示模式：guided 循序渐进 / direct 有问必答")
    private String hintMode;

    @Schema(description = "思考强度：none 不思考 / low / high / max（默认 low）")
    private String thinkingEffort;

    /**
     * 提交后点评：判完题鸭鸭看结果说一句。关了不调用模型，也不在对话里留记录
     */
    private Boolean submitReaction;

    /**
     * 自动压缩上下文：开着时上下文到 6.4 万 token 就整理早先的对话；关了只在快满（窗口的 80%）时整理
     */
    private Boolean autoCompact;

    @Schema(description = "是否为模拟模式（开发环境默认开启，回复是固定话术）")
    private Boolean mockMode;
}
