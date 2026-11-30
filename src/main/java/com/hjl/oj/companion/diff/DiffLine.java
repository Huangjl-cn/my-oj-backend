package com.hjl.oj.companion.diff;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 按行比较结果里的一行。
 *
 * @param type    keep 没变 / del 删掉的 / add 加上的 / gap 中间省略了一段没变的行
 * @param oldLine 在改之前的行号（add、gap 为空）
 * @param newLine 在改之后的行号（del、gap 为空）
 * @param text    这一行的内容（gap 为空）
 */
@Schema(description = "按行比较结果里的一行")
public record DiffLine(
        @Schema(description = "keep 没变 / del 删掉的 / add 加上的 / gap 省略了一段没变的行") String type,
        @Schema(description = "改之前的行号，add 和 gap 没有") Integer oldLine,
        @Schema(description = "改之后的行号，del 和 gap 没有") Integer newLine,
        @Schema(description = "这一行的内容，gap 没有") String text) {

    public static final String KEEP = "keep";

    public static final String DEL = "del";

    public static final String ADD = "add";

    public static final String GAP = "gap";
}
