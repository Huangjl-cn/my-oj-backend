package com.hjl.oj.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 用户上传的图片。文件在存储里（线上 OSS），页面上的地址是 /img/ + objectKey
 */
@TableName(value = "image")
@Data
public class Image implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 存储里的文件名，如 check/note/2026/12/&lt;32 位随机&gt;.webp
     */
    private String objectKey;

    /**
     * 上传的人
     */
    private Long userId;

    /**
     * 用途，见 ImagePurposeEnum
     */
    private String purpose;

    private String contentType;

    /**
     * 字节数
     */
    private Integer size;

    private Integer width;

    private Integer height;

    private Date createTime;

    private Date updateTime;

    /**
     * 1 = 文件已从存储里删掉
     */
    @TableLogic
    private Integer isDelete;
}
