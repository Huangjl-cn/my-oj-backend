package com.hjl.oj.image;

import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 图片上传的部署配置（image.*）。给用户的限额不在这里，在网站上配置（SystemSettingService.getImageLimits）
 */
@Data
@ConfigurationProperties(prefix = "image")
public class ImageProperties {

    /**
     * 存储方式：local 本机目录（开发）/ oss 阿里云 OSS（线上）
     */
    private String storage = "local";

    /**
     * 单个文件的系统上限（字节），管理员也受它限制；网站上配置的单张上限不能超过它。
     * 和 spring.servlet.multipart.max-file-size 保持一致
     */
    private long hardMaxBytes = 10L * 1024 * 1024;

    /**
     * 后端自己按 /api/image/raw/** 提供图片。只在开发环境打开：线上 nginx 直接从 OSS 内网取
     */
    private boolean serveRaw = false;

    private Local local = new Local();

    private Oss oss = new Oss();

    private Cleanup cleanup = new Cleanup();

    @Data
    public static class Local {

        /**
         * 图片放在哪个目录；不配时用系统临时目录下的 my-oj/images
         */
        private String dir;
    }

    @Data
    public static class Oss {

        /**
         * 线上用内网地址 oss-cn-beijing-internal.aliyuncs.com（不收流量费）
         */
        private String endpoint;

        private String bucket;

        @ToString.Exclude
        private String accessKeyId;

        @ToString.Exclude
        private String accessKeySecret;
    }

    @Data
    public static class Cleanup {

        /**
         * 是否每天清理没有内容在用的图片（测试里关掉）
         */
        private boolean enabled = true;

        /**
         * 上传超过这么多天、又没有任何内容在用的图才删：留时间给撤销、还没保存的草稿
         */
        private int graceDays = 7;

        /**
         * 每次最多删多少张，剩下的下次再删
         */
        private int batchSize = 500;

        /**
         * 什么时候清理（cron），默认每天 4:30
         */
        private String cron = "0 30 4 * * *";
    }
}
