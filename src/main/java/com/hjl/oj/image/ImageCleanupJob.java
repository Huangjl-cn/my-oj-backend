package com.hjl.oj.image;

import com.hjl.oj.model.entity.ImageCleanupRun;
import jakarta.annotation.Resource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每天删一次没有内容在用的图（上传超过 image.cleanup.grace-days 天），每次都记一条清理记录
 */
@Component
@ConditionalOnProperty(prefix = "image.cleanup", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ImageCleanupJob {

    @Resource
    private ImageCleanupRunner runner;

    @Scheduled(cron = "${image.cleanup.cron:0 30 4 * * *}")
    public void schedule() {
        runner.start(ImageCleanupRun.SCHEDULE, null);
    }
}
