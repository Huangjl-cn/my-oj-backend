package com.hjl.oj.image;

import com.hjl.oj.model.enums.ImagePurposeEnum;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageKeysTest {

    private static final String NOTE_KEY = "check/note/2026/12/0123456789abcdef0123456789abcdef.webp";

    @Test
    void newKeysAreSortedByAccessPurposeAndMonth() {
        String key = ImageKeys.newKey(false, ImagePurposeEnum.NOTE, "png", LocalDate.of(2026, 3, 9));
        String other = ImageKeys.newKey(true, ImagePurposeEnum.QUESTION, "webp", LocalDate.of(2026, 12, 1));

        assertTrue(key.matches("check/note/2026/03/[0-9a-f]{32}\\.png"), key);
        assertTrue(other.matches("pub/question/2026/12/[0-9a-f]{32}\\.webp"), other);
        assertTrue(ImageKeys.isValidKey(key));
        assertFalse(ImageKeys.isPublic(key));
        assertTrue(ImageKeys.isPublic(other));
        assertNotEquals(key, ImageKeys.newKey(false, ImagePurposeEnum.NOTE, "png", LocalDate.of(2026, 3, 9)));

        String avatar = ImageKeys.newKey(true, ImagePurposeEnum.AVATAR, "webp", LocalDate.of(2026, 12, 4));
        assertTrue(ImageKeys.isAvatarKey(avatar));
        assertFalse(ImageKeys.isAvatarKey(other));
        assertFalse(ImageKeys.isAvatarKey(null));

        String feedback = ImageKeys.newKey(false, ImagePurposeEnum.FEEDBACK, "png", LocalDate.of(2026, 12, 9));
        assertTrue(feedback.matches("check/feedback/2026/12/[0-9a-f]{32}\\.png"), feedback);
        assertTrue(ImageKeys.isValidKey(feedback));

        String chat = ImageKeys.newKey(false, ImagePurposeEnum.CHAT, "webp", LocalDate.of(2026, 12, 11));
        assertTrue(chat.matches("check/chat/2026/12/[0-9a-f]{32}\\.webp"), chat);
        assertTrue(ImageKeys.isValidKey(chat));
        assertEquals(chat, ImageKeys.keyFromUrl("https://myoj.space/img/" + chat));
    }

    @Test
    void readsKeysFromSiteAddressesOnly() {
        assertEquals(NOTE_KEY, ImageKeys.keyFromUrl("/img/" + NOTE_KEY));
        assertEquals(NOTE_KEY, ImageKeys.keyFromUrl("https://myoj.space/img/" + NOTE_KEY + "?v=1#top"));
        assertEquals(NOTE_KEY, ImageKeys.keyFromUrl(" /img/" + NOTE_KEY + " "));
        assertEquals("/img/" + NOTE_KEY, ImageKeys.url(NOTE_KEY));

        assertNull(ImageKeys.keyFromUrl(null));
        assertNull(ImageKeys.keyFromUrl("/img/check/note/../../etc/passwd"));
        assertNull(ImageKeys.keyFromUrl("/img/check/note/2026/12/short.webp"));
        assertNull(ImageKeys.keyFromUrl("/img/check/note/2026/12/0123456789abcdef0123456789abcdef.svg"));
        assertNull(ImageKeys.keyFromUrl("/img/backup/note/2026/12/0123456789abcdef0123456789abcdef.png"));
        assertNull(ImageKeys.keyFromUrl("/api/img/" + NOTE_KEY));
        assertNull(ImageKeys.keyFromUrl("https://example.com"));
    }

    @Test
    void findsEveryImageUsedInMarkdownOnce() {
        String pub = "pub/question/2026/11/fedcba9876543210fedcba9876543210.png";
        String markdown = "题面 ![图1](/img/" + NOTE_KEY + ")\n"
                + "<img src=\"https://myoj.space/img/" + pub + "\" width=300>\n"
                + "再用一次 ![](/img/" + NOTE_KEY + ")\n"
                + "外站的 ![](https://example.com/a.png) 不算";

        assertEquals(List.of(NOTE_KEY, pub), List.copyOf(ImageKeys.keysIn(markdown, null, "")));
        assertTrue(ImageKeys.keysIn((String[]) null).isEmpty());
        assertTrue(ImageKeys.keysIn("没有图").isEmpty());
    }
}
