package com.hjl.oj.image;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageSnifferTest {

    @Test
    void readsPngSizeFromTheHeaderChunk() throws IOException {
        ImageSniffer.SniffedImage image = sniff(png(800, 600));

        assertNotNull(image);
        assertEquals("image/png", image.contentType());
        assertEquals("png", image.extension());
        assertEquals(800, image.width());
        assertEquals(600, image.height());
        assertFalse(image.isGif());
    }

    @Test
    void skipsJpegSegmentsBeforeTheFrameHeader() throws IOException {
        Bytes jpeg = new Bytes().put(0xff, 0xd8);
        // 一个很大的 EXIF 段，帧头在它后面
        jpeg.put(0xff, 0xe1).be16(30_002).fill(30_000);
        jpeg.put(0xff, 0xff, 0xc2).be16(17).put(8).be16(1080).be16(1920).fill(12);

        ImageSniffer.SniffedImage image = sniff(jpeg.bytes());

        assertNotNull(image);
        assertEquals("image/jpeg", image.contentType());
        assertEquals("jpg", image.extension());
        assertEquals(1920, image.width());
        assertEquals(1080, image.height());
    }

    @Test
    void readsGifLogicalScreenSize() throws IOException {
        byte[] gif = new Bytes().ascii("GIF89a").le16(320).le16(240).fill(8).bytes();

        ImageSniffer.SniffedImage image = sniff(gif);

        assertNotNull(image);
        assertTrue(image.isGif());
        assertEquals(320, image.width());
        assertEquals(240, image.height());
    }

    @Test
    void readsAllThreeKindsOfWebp() throws IOException {
        byte[] extended = riff().ascii("VP8X").le32(10).put(0, 0, 0, 0).le24(1599).le24(899).bytes();
        byte[] lossy = riff().ascii("VP8 ").le32(10).put(0, 0, 0).put(0x9d, 0x01, 0x2a).le16(640).le16(480)
                .bytes();
        int bits = (1023 - 1) | (767 - 1) << 14;
        byte[] lossless = riff().ascii("VP8L").le32(5).put(0x2f).le32(bits).put(0).bytes();

        assertSize(sniff(extended), 1600, 900);
        assertSize(sniff(lossy), 640, 480);
        assertSize(sniff(lossless), 1023, 767);
        assertEquals("webp", sniff(lossy).extension());
    }

    @Test
    void refusesSvgAndOtherFiles() throws IOException {
        assertNull(sniff("<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
                .getBytes(StandardCharsets.UTF_8)));
        assertNull(sniff("just some text, not an image".getBytes(StandardCharsets.UTF_8)));
        assertNull(sniff(new byte[]{1, 2, 3}));
    }

    @Test
    void refusesBrokenOrEmptyImages() throws IOException {
        byte[] full = png(10, 10);
        byte[] cut = java.util.Arrays.copyOf(full, 20);
        assertNull(sniff(cut));
        assertNull(sniff(png(0, 10)));
        // JPEG 到开始扫描都没有帧头
        assertNull(sniff(new Bytes().put(0xff, 0xd8, 0xff, 0xda).be16(4).fill(20).bytes()));
        // JPEG 段长度不够
        assertNull(sniff(new Bytes().put(0xff, 0xd8, 0xff, 0xe0).be16(2000).fill(10).bytes()));
    }

    private static void assertSize(ImageSniffer.SniffedImage image, int width, int height) {
        assertNotNull(image);
        assertEquals(width, image.width());
        assertEquals(height, image.height());
    }

    private static ImageSniffer.SniffedImage sniff(byte[] bytes) throws IOException {
        return ImageSniffer.sniff(new ByteArrayInputStream(bytes));
    }

    static byte[] png(int width, int height) {
        return new Bytes().put(0x89).ascii("PNG").put(0x0d, 0x0a, 0x1a, 0x0a).be32(13).ascii("IHDR")
                .be32(width).be32(height).put(8, 6, 0, 0, 0).be32(0).bytes();
    }

    private static Bytes riff() {
        return new Bytes().ascii("RIFF").le32(100).ascii("WEBP");
    }

    /**
     * 拼字节
     */
    static final class Bytes {

        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Bytes put(int... values) {
            for (int value : values) {
                out.write(value);
            }
            return this;
        }

        Bytes ascii(String text) {
            out.writeBytes(text.getBytes(StandardCharsets.US_ASCII));
            return this;
        }

        Bytes fill(int count) {
            out.writeBytes(new byte[count]);
            return this;
        }

        Bytes be16(int value) {
            return put(value >> 8 & 0xff, value & 0xff);
        }

        Bytes be32(int value) {
            return put(value >>> 24, value >> 16 & 0xff, value >> 8 & 0xff, value & 0xff);
        }

        Bytes le16(int value) {
            return put(value & 0xff, value >> 8 & 0xff);
        }

        Bytes le24(int value) {
            return put(value & 0xff, value >> 8 & 0xff, value >> 16 & 0xff);
        }

        Bytes le32(int value) {
            return put(value & 0xff, value >> 8 & 0xff, value >> 16 & 0xff, value >>> 24);
        }

        byte[] bytes() {
            return out.toByteArray();
        }
    }
}
