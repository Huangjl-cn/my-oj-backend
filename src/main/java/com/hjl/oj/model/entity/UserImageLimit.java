package com.hjl.oj.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 管理员给某个人单独设的图片上传限额：每一项为空就用默认限额
 */
@TableName(value = "user_image_limit")
@Data
public class UserImageLimit implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.INPUT)
    private Long userId;

    private Long maxBytes;

    private Long gifMaxBytes;

    private Integer dailyCount;

    private Long quotaBytes;

    /**
     * 最后改的管理员
     */
    private Long updatedBy;

    private Date createTime;

    private Date updateTime;
}
