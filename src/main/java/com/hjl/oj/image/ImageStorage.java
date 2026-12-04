package com.hjl.oj.image;

import java.io.IOException;
import java.io.InputStream;

/**
 * 放图片文件的地方：线上阿里云 OSS（OssImageStorage），开发环境本机目录（LocalImageStorage）。
 * key 是 ImageKeys 生成的文件名，调用前已经校验过格式
 */
public interface ImageStorage {

    /**
     * 写入一个文件，边读边写，不把整个文件读进内存
     */
    void put(String key, InputStream content, long size, String contentType) throws IOException;

    /**
     * 删除一个文件；本来就没有也算成功
     */
    void delete(String key) throws IOException;

    /**
     * 读一个文件（只有开发环境由后端提供图片时用）；没有时抛 java.nio.file.NoSuchFileException
     */
    InputStream open(String key) throws IOException;
}
