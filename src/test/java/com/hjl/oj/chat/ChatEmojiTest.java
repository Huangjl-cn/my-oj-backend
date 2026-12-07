package com.hjl.oj.chat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatEmojiTest {

    @Test
    void emojiAndTheirSequencesAreReactions() {
        assertTrue(ChatEmoji.isEmoji("👍"));
        assertTrue(ChatEmoji.isEmoji("❤️"));
        assertTrue(ChatEmoji.isEmoji("👍🏽"));
        assertTrue(ChatEmoji.isEmoji("👨‍👩‍👧‍👦"));
        assertTrue(ChatEmoji.isEmoji("1️⃣"));
        assertTrue(ChatEmoji.isEmoji("🎉"));
    }

    @Test
    void wordsAreNotReactions() {
        assertFalse(ChatEmoji.isEmoji(null));
        assertFalse(ChatEmoji.isEmoji(""));
        assertFalse(ChatEmoji.isEmoji("好"));
        assertFalse(ChatEmoji.isEmoji("ok"));
        // 数字本身算 Emoji 属性，但不是图形表情
        assertFalse(ChatEmoji.isEmoji("1"));
        assertFalse(ChatEmoji.isEmoji("👍好"));
        assertFalse(ChatEmoji.isEmoji("👍".repeat(ChatEmoji.MAX_CODE_POINTS + 1)));
    }

    @Test
    void stickersAreAFixedSet() {
        assertTrue(ChatStickers.isValid("ac"));
        assertTrue(ChatStickers.isValid("konjac"));
        assertFalse(ChatStickers.isValid("AC"));
        assertFalse(ChatStickers.isValid(null));
        assertEquals("%%%", ChatStickers.nameOf("mo"));
    }
}
