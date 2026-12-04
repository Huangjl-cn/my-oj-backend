package com.hjl.oj.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 上传好的图片
 */
@Data
@Schema(description = "上传好的图片")
public class ImageUploadVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "站内地址，如 /img/check/note/2026/12/….webp，直接写进 Markdown")
    private String url;

    private Integer width;

    private Integer height;

    @Schema(description = "字节数")
    private Integer size;
}
