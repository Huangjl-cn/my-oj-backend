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
 * 一张图被一篇内容用着。保存题目、笔记时按正文重写，删内容时删掉；没有引用的图过几天被清理
 */
@TableName(value = "image_ref")
@Data
public class ImageRef implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long imageId;

    /**
     * 内容类型，见 ImagePurposeEnum
     */
    private String refType;

    /**
     * 题目 id / 笔记 id / 用户 id（头像）
     */
    private Long refId;

    private Date createTime;
}
