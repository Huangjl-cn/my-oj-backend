package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 标程运行任务的进度和结果
 */
@Data
public class StandardRunVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String taskId;

    @Schema(description = "waiting 排队 / running 运行中 / done 跑完 / failed 整体失败（比如编译错误），看 message")
    private String status;

    @Schema(description = "整体失败的原因")
    private String message;

    private Integer total;

    private Integer finished;

    @Schema(description = "跑过的用例里最长的 CPU 时间（毫秒）")
    private Long maxTime;

    @Schema(description = "从请求的 from 开始的结果，按跑完的顺序")
    private List<StandardRunCaseResult> results;

    /**
     * 一个用例的结果
     */
    @Data
    public static class StandardRunCaseResult implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        private String key;

        @Schema(description = "标程在这个用例上正常跑完、输出合法")
        private Boolean ok;

        @Schema(description = "标程的输出（整理成紧凑的 JSON）")
        private String output;

        @Schema(description = "核对时：和已有的预期输出是否一致；没有预期输出时为 null")
        private Boolean same;

        @Schema(description = "没跑成的原因，比如超时")
        private String message;
    }
}
