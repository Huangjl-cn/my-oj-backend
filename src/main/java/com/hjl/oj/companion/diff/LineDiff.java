package com.hjl.oj.companion.diff;

import com.github.difflib.DiffUtils;
import com.github.difflib.patch.AbstractDelta;
import com.github.difflib.patch.Patch;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 两段文本按行比较的结果：加了几行、删了几行，以及给前端展示的逐行改动（改动前后各带几行没变的作上下文）。
 *
 * @param added     加上的行数
 * @param removed   删掉的行数
 * @param lines     逐行改动；两处改动之间没变的行太多时用一行 gap 代替
 * @param truncated 逐行改动太长，只保留了前 {@link #MAX_LINES} 行（行数统计仍是全部的）
 */
@Schema(description = "按行比较的结果：加减行数和逐行改动")
public record LineDiff(
        @Schema(description = "加上的行数") int added,
        @Schema(description = "删掉的行数") int removed,
        @Schema(description = "逐行改动，改动前后各带几行没变的") List<DiffLine> lines,
        @Schema(description = "逐行改动太长，只保留了前面一部分") boolean truncated) {

    /**
     * 改动前后各带几行没变的
     */
    public static final int CONTEXT = 3;

    /**
     * 逐行改动最多保留的行数，免得整篇改写时消息里存两份全文
     */
    public static final int MAX_LINES = 400;

    /**
     * 比较两段文本（换行应已统一为 \n）
     *
     * @param startLine 第一行的行号：两段文本是从同一个位置截出来的，改前改后的行号都从这里数
     */
    public static LineDiff between(String before, String after, int startLine) {
        List<String> oldLines = splitLines(before);
        List<String> newLines = splitLines(after);
        Patch<String> patch = DiffUtils.diff(oldLines, newLines);
        Builder builder = new Builder(startLine);
        int oldPos = 0;
        int newPos = 0;
        List<AbstractDelta<String>> deltas = patch.getDeltas();
        for (int i = 0; i < deltas.size(); i++) {
            AbstractDelta<String> delta = deltas.get(i);
            int sourcePos = delta.getSource().getPosition();
            int targetPos = delta.getTarget().getPosition();
            builder.unchanged(oldLines, oldPos, newPos, sourcePos - oldPos, i == 0 ? Run.LEADING : Run.MIDDLE);
            List<String> removed = delta.getSource().getLines();
            for (int j = 0; j < removed.size(); j++) {
                builder.removed(sourcePos + j, removed.get(j));
            }
            List<String> added = delta.getTarget().getLines();
            for (int j = 0; j < added.size(); j++) {
                builder.added(targetPos + j, added.get(j));
            }
            oldPos = sourcePos + removed.size();
            newPos = targetPos + added.size();
        }
        if (!deltas.isEmpty()) {
            builder.unchanged(oldLines, oldPos, newPos, oldLines.size() - oldPos, Run.TRAILING);
        }
        return builder.build();
    }

    /**
     * 按 \n 拆成行；结尾的换行不算多出一个空行
     */
    static List<String> splitLines(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>(Arrays.asList(text.split("\n", -1)));
        if (text.endsWith("\n")) {
            lines.remove(lines.size() - 1);
        }
        return lines;
    }

    /**
     * 一段没变的行在哪：第一处改动之前、两处改动之间、最后一处改动之后
     */
    private enum Run {
        LEADING, MIDDLE, TRAILING
    }

    private static final class Builder {

        private final int startLine;

        private final List<DiffLine> lines = new ArrayList<>();

        private int added;

        private int removed;

        private boolean truncated;

        Builder(int startLine) {
            this.startLine = startLine;
        }

        void unchanged(List<String> oldLines, int oldPos, int newPos, int length, Run run) {
            if (length <= 0) {
                return;
            }
            switch (run) {
                case LEADING -> keep(oldLines, oldPos, newPos, Math.max(0, length - CONTEXT), length);
                case TRAILING -> keep(oldLines, oldPos, newPos, 0, Math.min(CONTEXT, length));
                case MIDDLE -> {
                    if (length <= CONTEXT * 2) {
                        keep(oldLines, oldPos, newPos, 0, length);
                    } else {
                        keep(oldLines, oldPos, newPos, 0, CONTEXT);
                        add(new DiffLine(DiffLine.GAP, null, null, null));
                        keep(oldLines, oldPos, newPos, length - CONTEXT, length);
                    }
                }
            }
        }

        private void keep(List<String> oldLines, int oldPos, int newPos, int from, int to) {
            for (int i = from; i < to; i++) {
                add(new DiffLine(DiffLine.KEEP, startLine + oldPos + i, startLine + newPos + i, oldLines.get(oldPos + i)));
            }
        }

        void removed(int index, String text) {
            removed++;
            add(new DiffLine(DiffLine.DEL, startLine + index, null, text));
        }

        void added(int index, String text) {
            added++;
            add(new DiffLine(DiffLine.ADD, null, startLine + index, text));
        }

        private void add(DiffLine line) {
            if (lines.size() >= MAX_LINES) {
                truncated = true;
                return;
            }
            lines.add(line);
        }

        LineDiff build() {
            return new LineDiff(added, removed, List.copyOf(lines), truncated);
        }
    }
}
