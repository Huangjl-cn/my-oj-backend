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
 * 管理员在网站上改的系统设置：一组设置一行，值是 JSON
 */
@TableName(value = "system_setting")
@Data
public class SystemSetting implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.INPUT)
    private String settingKey;

    private String settingValue;

    /**
     * 最后改的管理员
     */
    private Long updatedBy;

    private Date updateTime;
}
