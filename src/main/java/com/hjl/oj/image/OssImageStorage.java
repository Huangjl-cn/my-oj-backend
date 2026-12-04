package com.hjl.oj.image;

import com.aliyun.oss.ClientBuilderConfiguration;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.OSSErrorCode;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.ObjectMetadata;
import org.springframework.beans.factory.DisposableBean;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;

/**
 * 线上：图片放在阿里云 OSS。后端经内网地址读写（不收流量费），用的是只能读写这个 Bucket 的子账号
 */
public class OssImageStorage implements ImageStorage, DisposableBean {

    private final OSS client;

    private final String bucket;

    public OssImageStorage(ImageProperties.Oss config) {
        ClientBuilderConfiguration clientConfig = new ClientBuilderConfiguration();
        // 一台 2G 内存的服务器，连接不用多
        clientConfig.setMaxConnections(16);
        clientConfig.setConnectionTimeout(5_000);
        clientConfig.setSocketTimeout(30_000);
        this.client = new OSSClientBuilder().build(config.getEndpoint(), config.getAccessKeyId(),
                config.getAccessKeySecret(), clientConfig);
        this.bucket = config.getBucket();
    }

    @Override
    public void put(String key, InputStream content, long size, String contentType) throws IOException {
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentLength(size);
        metadata.setContentType(contentType);
        try {
            client.putObject(bucket, key, content, metadata);
        } catch (RuntimeException e) {
            throw new IOException("写入 OSS 失败：" + e.getMessage(), e);
        }
    }

    @Override
    public void delete(String key) throws IOException {
        try {
            // 文件本来就不存在时 OSS 也返回成功
            client.deleteObject(bucket, key);
        } catch (RuntimeException e) {
            throw new IOException("删除 OSS 文件失败：" + e.getMessage(), e);
        }
    }

    @Override
    public InputStream open(String key) throws IOException {
        try {
            return client.getObject(bucket, key).getObjectContent();
        } catch (OSSException e) {
            if (OSSErrorCode.NO_SUCH_KEY.equals(e.getErrorCode())) {
                throw new NoSuchFileException(key);
            }
            throw new IOException("读取 OSS 文件失败：" + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new IOException("读取 OSS 文件失败：" + e.getMessage(), e);
        }
    }

    @Override
    public void destroy() {
        client.shutdown();
    }
}
