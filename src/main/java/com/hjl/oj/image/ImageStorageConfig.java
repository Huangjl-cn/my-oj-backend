package com.hjl.oj.image;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;
import java.util.Locale;

/**
 * 按 image.storage 选存储：oss 时缺配置直接启动失败，不会悄悄退回本机目录
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(ImageProperties.class)
public class ImageStorageConfig {

    @Bean
    public ImageStorage imageStorage(ImageProperties properties) {
        String storage = StringUtils.defaultString(properties.getStorage()).trim().toLowerCase(Locale.ROOT);
        if ("oss".equals(storage)) {
            ImageProperties.Oss oss = properties.getOss();
            if (StringUtils.isAnyBlank(oss.getEndpoint(), oss.getBucket(), oss.getAccessKeyId(),
                    oss.getAccessKeySecret())) {
                throw new IllegalStateException(
                        "image.storage=oss 时必须配置 image.oss.endpoint、bucket、access-key-id、access-key-secret");
            }
            log.info("图片存储：OSS，Bucket {}，地址 {}", oss.getBucket(), oss.getEndpoint());
            return new OssImageStorage(oss);
        }
        if (!"local".equals(storage)) {
            throw new IllegalStateException("image.storage 只能是 local 或 oss，现在是：" + properties.getStorage());
        }
        String dir = properties.getLocal().getDir();
        Path root = StringUtils.isBlank(dir)
                ? Path.of(System.getProperty("java.io.tmpdir"), "my-oj", "images")
                : Path.of(dir);
        LocalImageStorage local = new LocalImageStorage(root);
        log.info("图片存储：本机目录 {}", local.getRoot());
        return local;
    }
}
