package com.hjl.oj.model.dto.image;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 管理员删一张图（比如违规的）：立刻从存储里删掉，不等清理
 */
@Data
public class ImageDeleteRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "图片地址，/img/… 或带域名的完整地址")
    private String url;
}
