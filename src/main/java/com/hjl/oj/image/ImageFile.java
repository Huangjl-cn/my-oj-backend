package com.hjl.oj.image;

import java.io.InputStream;

/**
 * 打开的图片文件（开发环境由后端提供图片时用），用完要关掉 content
 */
public record ImageFile(String contentType, InputStream content) {
}
