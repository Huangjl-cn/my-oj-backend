package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 一条通知。文字由页面按 type + result 拼
 */
@Data
@Schema(description = "通知")
public class NotificationVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    @Schema(description = "feedback 题目反馈 / report 举报 / review 题目审核")
    private String type;

    @Schema(description = "反馈 fixed 已修复、declined 不用改；举报 handled 已处理、rejected 没有违规；"
            + "审核 approved 通过、rejected 没通过、removed 下架")
    private String result;

    @Schema(description = "反馈、举报、题目的 id")
    private Long refId;

    @Schema(description = "点开去哪道题（反馈、审核）")
    private Long questionId;

    @Schema(description = "反馈的类型（statement、case、starter、solution、other）；举报的是 message 消息还是 user 资料")
    private String subType;

    @Schema(description = "发通知时的题目名、被举报人的名字（可能为空）")
    private String title;

    @Schema(description = "管理员的回复、没通过的理由")
    private String content;

    @Schema(description = "读过了")
    private Boolean read;

    private Date createTime;
}
