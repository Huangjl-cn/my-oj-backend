package com.hjl.oj.image;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * 只看文件头认图片：PNG、JPEG、GIF、WebP，并读出宽高。不解码整张图，内存只用几十个字节；
 * 扩展名和浏览器报的类型都不可信，以这里认出来的为准。SVG 等其他格式一律不认（SVG 能带脚本）
 */
public final class ImageSniffer {

    /**
     * 认出来的图片
     *
     * @param contentType 如 image/png
     * @param extension   存储里文件名的扩展名，如 png、jpg
     */
    public record SniffedImage(String contentType, String extension, int width, int height) {

        public boolean isGif() {
            return "gif".equals(extension);
        }
    }

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};

    private ImageSniffer() {
    }

    /**
     * 认不出来（不是这四种图片、文件头坏了、宽高为 0）时返回 null；读取出错抛 IOException
     */
    public static SniffedImage sniff(InputStream input) throws IOException {
        DataInputStream in = new DataInputStream(input);
        byte[] head = new byte[12];
        if (in.readNBytes(head, 0, head.length) < head.length) {
            return null;
        }
        try {
            if (Arrays.equals(head, 0, 8, PNG, 0, 8)) {
                return png(head, in);
            }
            if ((head[0] & 0xff) == 0xff && (head[1] & 0xff) == 0xd8) {
                return jpeg(head, in);
            }
            if (head[0] == 'G' && head[1] == 'I' && head[2] == 'F' && head[3] == '8'
                    && (head[4] == '7' || head[4] == '9') && head[5] == 'a') {
                return valid("image/gif", "gif", le16(head, 6), le16(head, 8));
            }
            if (head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                    && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P') {
                return webp(in);
            }
        } catch (EOFException e) {
            // 文件在该有宽高的地方就结束了
            return null;
        }
        return null;
    }

    /**
     * PNG：8 字节签名之后第一个块必须是 IHDR，里面先是宽、再是高（大端 4 字节）
     */
    private static SniffedImage png(byte[] head, DataInputStream in) throws IOException {
        byte[] rest = in.readNBytes(12);
        if (rest.length < 12 || rest[0] != 'I' || rest[1] != 'H' || rest[2] != 'D' || rest[3] != 'R') {
            return null;
        }
        return valid("image/png", "png", be32(rest, 4), be32(rest, 8));
    }

    /**
     * JPEG：从第 3 个字节起是一串段（FF + 标记 + 2 字节长度），跳过前面的段（EXIF 之类可能有几十 KB），
     * 找到帧头 SOFn，里面是精度、高、宽
     */
    private static SniffedImage jpeg(byte[] head, DataInputStream input) throws IOException {
        // 文件头已经读掉 12 个字节，接回去当作一个流继续读
        DataInputStream in = new DataInputStream(new SequenceInputStream(
                new ByteArrayInputStream(head, 2, head.length - 2), input));
        while (true) {
            int b = in.readUnsignedByte();
            if (b != 0xff) {
                return null;
            }
            int marker = in.readUnsignedByte();
            while (marker == 0xff) {
                // 段之间可以有多余的 FF 填充
                marker = in.readUnsignedByte();
            }
            if (marker == 0xd8 || marker == 0x01 || (marker >= 0xd0 && marker <= 0xd7)) {
                // 这些标记没有长度
                continue;
            }
            if (marker == 0xd9 || marker == 0xda) {
                // 图像结束或开始扫描了，还没见到帧头
                return null;
            }
            int length = in.readUnsignedShort();
            if (length < 2) {
                return null;
            }
            if (isStartOfFrame(marker)) {
                in.readUnsignedByte();
                int height = in.readUnsignedShort();
                int width = in.readUnsignedShort();
                return valid("image/jpeg", "jpg", width, height);
            }
            in.skipNBytes(length - 2L);
        }
    }

    /**
     * SOF0–SOF15，除了 DHT（C4）、JPG（C8）、DAC（CC）
     */
    private static boolean isStartOfFrame(int marker) {
        return marker >= 0xc0 && marker <= 0xcf && marker != 0xc4 && marker != 0xc8 && marker != 0xcc;
    }

    /**
     * WebP：RIFF 头之后第一个块是 VP8X（扩展格式，画布宽高减一各 3 字节）、VP8 （有损）或 VP8L（无损）
     */
    private static SniffedImage webp(DataInputStream in) throws IOException {
        // 块类型 4 字节 + 块长度 4 字节，之后是块内容（偏移量都从块内容算起）
        byte[] header = in.readNBytes(8);
        if (header.length < 8) {
            return null;
        }
        String type = new String(header, 0, 4, StandardCharsets.US_ASCII);
        switch (type) {
            case "VP8X" -> {
                // 1 字节标记 + 3 字节保留，再是画布宽、高减一（各 3 字节）
                byte[] data = readFully(in, 10);
                int width = 1 + (data[4] & 0xff | (data[5] & 0xff) << 8 | (data[6] & 0xff) << 16);
                int height = 1 + (data[7] & 0xff | (data[8] & 0xff) << 8 | (data[9] & 0xff) << 16);
                return valid("image/webp", "webp", width, height);
            }
            case "VP8 " -> {
                // 3 字节帧标记之后是起始码 9D 01 2A，再是宽、高（各 14 位）
                byte[] data = readFully(in, 10);
                if ((data[3] & 0xff) != 0x9d || (data[4] & 0xff) != 0x01 || (data[5] & 0xff) != 0x2a) {
                    return null;
                }
                return valid("image/webp", "webp", le16(data, 6) & 0x3fff, le16(data, 8) & 0x3fff);
            }
            case "VP8L" -> {
                // 签名 0x2F，之后 14 位宽减一、14 位高减一
                byte[] data = readFully(in, 5);
                if ((data[0] & 0xff) != 0x2f) {
                    return null;
                }
                int bits = data[1] & 0xff | (data[2] & 0xff) << 8 | (data[3] & 0xff) << 16
                        | (data[4] & 0xff) << 24;
                return valid("image/webp", "webp", 1 + (bits & 0x3fff), 1 + ((bits >>> 14) & 0x3fff));
            }
            default -> {
                return null;
            }
        }
    }

    private static byte[] readFully(DataInputStream in, int length) throws IOException {
        byte[] data = new byte[length];
        in.readFully(data);
        return data;
    }

    private static SniffedImage valid(String contentType, String extension, int width, int height) {
        if (width <= 0 || height <= 0) {
            return null;
        }
        return new SniffedImage(contentType, extension, width, height);
    }

    private static int le16(byte[] bytes, int offset) {
        return bytes[offset] & 0xff | (bytes[offset + 1] & 0xff) << 8;
    }

    private static int be32(byte[] bytes, int offset) {
        return (bytes[offset] & 0xff) << 24 | (bytes[offset + 1] & 0xff) << 16
                | (bytes[offset + 2] & 0xff) << 8 | bytes[offset + 3] & 0xff;
    }
}
