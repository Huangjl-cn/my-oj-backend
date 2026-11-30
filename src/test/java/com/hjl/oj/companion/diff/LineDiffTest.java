package com.hjl.oj.companion.diff;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LineDiffTest {

    @Test
    void onlyTheChangedLinesCountAndKeepTheirLineNumbers() {
        LineDiff diff = LineDiff.between("a\nb\nc\nd\ne\n", "a\nb\nC\nd\ne\n", 10);

        assertEquals(1, diff.added());
        assertEquals(1, diff.removed());
        assertEquals(List.of(
                new DiffLine(DiffLine.KEEP, 10, 10, "a"),
                new DiffLine(DiffLine.KEEP, 11, 11, "b"),
                new DiffLine(DiffLine.DEL, 12, null, "c"),
                new DiffLine(DiffLine.ADD, null, 12, "C"),
                new DiffLine(DiffLine.KEEP, 13, 13, "d"),
                new DiffLine(DiffLine.KEEP, 14, 14, "e")), diff.lines());
        assertFalse(diff.truncated());
    }

    @Test
    void addedLinesShiftTheNewLineNumbers() {
        LineDiff diff = LineDiff.between("a\nb\n", "a\nx\ny\nb\n", 1);

        assertEquals(2, diff.added());
        assertEquals(0, diff.removed());
        assertEquals(new DiffLine(DiffLine.KEEP, 2, 4, "b"), diff.lines().get(3));
    }

    @Test
    void longUnchangedRunsBecomeAGapWithContextOnBothSides() {
        String before = numbered(1, 30);
        String after = before.replace("line 2\n", "line two\n").replace("line 25\n", "line twenty-five\n");

        LineDiff diff = LineDiff.between(before, after, 1);

        List<String> types = diff.lines().stream().map(DiffLine::type).toList();
        // 第一处改动前只有 1 行，后面各带 3 行上下文，中间省略，最后一处后面带 3 行
        assertEquals(List.of("keep", "del", "add", "keep", "keep", "keep", "gap", "keep", "keep", "keep",
                "del", "add", "keep", "keep", "keep"), types);
        assertEquals(22, diff.lines().get(7).oldLine());
    }

    @Test
    void sameTextHasNoLinesAndATrailingNewlineIsNotALine() {
        LineDiff same = LineDiff.between("a\nb\n", "a\nb\n", 1);
        assertEquals(0, same.added() + same.removed());
        assertTrue(same.lines().isEmpty());

        LineDiff created = LineDiff.between("", "x\ny\n", 1);
        assertEquals(2, created.added());
        assertEquals(List.of(new DiffLine(DiffLine.ADD, null, 1, "x"), new DiffLine(DiffLine.ADD, null, 2, "y")),
                created.lines());
    }

    @Test
    void veryLongDiffsKeepTheCountsButTruncateTheLines() {
        LineDiff diff = LineDiff.between(numbered(1, 300), numbered(1001, 1300), 1);

        assertEquals(300, diff.added());
        assertEquals(300, diff.removed());
        assertEquals(LineDiff.MAX_LINES, diff.lines().size());
        assertTrue(diff.truncated());
    }

    private static String numbered(int from, int to) {
        return IntStream.rangeClosed(from, to).mapToObj(i -> "line " + i + "\n").collect(Collectors.joining());
    }
}
