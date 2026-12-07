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
 * 笔记、题单分享给了谁（只读）
 */
@TableName(value = "content_share")
@Data
public class ContentShare implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * note / list
     */
    private String resourceType;

    private Long resourceId;

    /**
     * 作者
     */
    private Long ownerId;

    /**
     * 分享给谁
     */
    private Long userId;

    private Date createTime;
}
