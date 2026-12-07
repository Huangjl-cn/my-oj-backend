package com.hjl.oj.chat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class SensitiveWordFilterTest {

    private final SensitiveWordFilter filter = new SensitiveWordFilter(List.of("博彩", "BadWord", "# 注释", " "));

    @Test
    void masksTheMatchedCharacters() {
        assertEquals("来玩**吧", filter.mask("来玩博彩吧"));
    }

    @Test
    void ignoresCase() {
        assertEquals("a ******* b", filter.mask("a badWORD b"));
    }

    @Test
    void seesThroughSpaces() {
        assertEquals("* * 网", filter.mask("博 彩 网"));
    }

    @Test
    void leavesCleanTextAlone() {
        String text = "这题用单调栈";
        assertSame(text, filter.mask(text));
        assertEquals("", filter.mask(""));
    }

    @Test
    void commentsAndBlankLinesAreNotWords() {
        assertEquals("# 注释", filter.mask("# 注释"));
    }

    @Test
    void theBundledListLoads() {
        assertEquals("**", new SensitiveWordFilter().mask("博彩"));
    }
}
