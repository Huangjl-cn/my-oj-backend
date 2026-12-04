package com.hjl.oj.service.impl;

import java.util.Locale;

/**
 * 给人看的文件大小：1.5MB、300KB、2GB
 */
final class ImageSizes {

    private static final long KB = 1024;

    private static final long MB = 1024 * KB;

    private static final long GB = 1024 * MB;

    private ImageSizes() {
    }

    static String format(long bytes) {
        if (bytes >= GB) {
            return trim(bytes / (double) GB) + "GB";
        }
        if (bytes >= MB) {
            return trim(bytes / (double) MB) + "MB";
        }
        if (bytes >= KB) {
            return trim(bytes / (double) KB) + "KB";
        }
        return bytes + "B";
    }

    private static String trim(double value) {
        String text = String.format(Locale.ROOT, "%.1f", value);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }
}
