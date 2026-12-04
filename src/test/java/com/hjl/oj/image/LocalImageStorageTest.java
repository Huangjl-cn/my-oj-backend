package com.hjl.oj.image;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalImageStorageTest {

    private static final String KEY = "check/note/2026/12/0123456789abcdef0123456789abcdef.png";

    @TempDir
    Path dir;

    @Test
    void keepsTheSameFoldersAsOss() throws IOException {
        LocalImageStorage storage = new LocalImageStorage(dir);
        byte[] content = "png bytes".getBytes(StandardCharsets.UTF_8);

        storage.put(KEY, new ByteArrayInputStream(content), content.length, "image/png");

        assertTrue(Files.isRegularFile(dir.resolve("check/note/2026/12")
                .resolve("0123456789abcdef0123456789abcdef.png")));
        try (InputStream in = storage.open(KEY)) {
            assertArrayEquals(content, in.readAllBytes());
        }
        storage.delete(KEY);
        assertFalse(Files.exists(dir.resolve(KEY)));
        // 删一个不存在的文件也算成功
        storage.delete(KEY);
        assertThrows(NoSuchFileException.class, () -> storage.open(KEY));
    }

    @Test
    void neverLeavesItsFolder() {
        LocalImageStorage storage = new LocalImageStorage(dir);

        assertThrows(IllegalArgumentException.class, () -> storage.resolve("../outside.png"));
    }
}
