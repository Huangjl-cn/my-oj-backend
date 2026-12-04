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
 * 一次清理（删掉没有内容在用的图片）：每天定时的或管理员手动的
 */
@TableName(value = "image_cleanup_run")
@Data
public class ImageCleanupRun implements Serializable {

    @Serial
    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    public static final String SCHEDULE = "schedule";

    public static final String MANUAL = "manual";

    public static final String RUNNING = "running";

    public static final String DONE = "done";

    public static final String FAILED = "failed";

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * schedule 每天定时 / manual 管理员手动
     */
    private String triggerType;

    /**
     * 手动清理的管理员
     */
    private Long operatorId;

    /**
     * running 进行中 / done 完成 / failed 出错
     */
    private String status;

    private Integer deletedCount;

    private Long freedBytes;

    /**
     * 删失败的张数，下次再删
     */
    private Integer failedCount;

    /**
     * 1 = 一次没删完，剩下的下次删
     */
    private Integer moreLeft;

    /**
     * 出错的原因
     */
    private String message;

    private Date startTime;

    private Date endTime;
}
