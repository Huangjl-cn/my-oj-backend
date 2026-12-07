package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 个人主页（要登录）。被封的只有 banned；关了做题记录的别人看不到 record 和「和我比」
 */
@Data
@Schema(description = "个人主页")
public class UserHomeVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "账号被封了：只有这一项和 card.id")
    private Boolean banned;

    /**
     * 资料和与我的关系（同用户卡片）
     */
    private UserCardVO card;

    @Schema(description = "加入时间")
    private Date createTime;

    @Schema(description = "他公开了做题记录（个人中心的开关）")
    private Boolean recordPublic;

    @Schema(description = "他出的、审核通过的题数")
    private Long authoredCount;

    /**
     * 做题记录；没公开、又不是自己时为空
     */
    private SolvedRecordVO record;

    @Schema(description = "我们都通过了的题数（看别人、他公开了记录时才有）")
    private Integer bothSolved;

    @Schema(description = "他通过了、我还没通过的题数")
    private Integer theirsOnly;

    @Schema(description = "我通过了、他还没通过的题数")
    private Integer mineOnly;
}
