package com.hjl.oj.image;

import com.hjl.oj.service.ImageService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 跑一次清理：每天的定时任务和管理员的「立即清理」都走这里，同一时间只跑一个。
 * 定时任务和判题调度共用一个线程，删文件要一张张调 OSS，所以放到单独的虚拟线程里做，不耽误判题
 */
@Slf4j
@Component
public class ImageCleanupRunner {

    private final AtomicBoolean running = new AtomicBoolean();

    @Resource
    private ImageService imageService;

    /**
     * 开始清理；已经在清理时返回 false
     *
     * @param triggerType ImageCleanupRun.SCHEDULE / MANUAL
     * @param operatorId  手动清理的管理员，定时的为 null
     */
    public boolean start(String triggerType, Long operatorId) {
        if (!running.compareAndSet(false, true)) {
            return false;
        }
        Thread.ofVirtual().name("image-cleanup").start(() -> {
            try {
                imageService.cleanup(triggerType, operatorId);
            } catch (RuntimeException e) {
                log.error("清理图片失败", e);
            } finally {
                running.set(false);
            }
        });
        return true;
    }

    public boolean isRunning() {
        return running.get();
    }
}
