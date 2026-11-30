package com.hjl.oj.companion.note;

import com.hjl.oj.companion.edit.EditClassifier;
import com.hjl.oj.companion.hint.HintLadder;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 鸭鸭往笔记里写的内容同样受提示档位约束：还没到「看答案」时，笔记的代码块里不能有新写的解题逻辑。
 *
 * <p>和改代码用同一个判断（{@link EditClassifier}）：框架、读写、注释可以写；用户自己代码里、笔记原文里已有的行照抄不算。
 * 文字部分的分寸和聊天回答一样由提示词约束。
 */
public final class NoteContentPolicy {

    private static final Pattern FENCE = Pattern.compile("^ {0,3}(```|~~~)\\s*([\\w+#-]*)");

    private static final Map<String, String> LANGUAGE_ALIASES = Map.of(
            "py", "python", "python3", "python", "c++", "cpp", "cc", "cpp", "c", "cpp",
            "js", "javascript", "golang", "go");

    private static final int LINE_PREVIEW_CHARS = 60;

    private NoteContentPolicy() {
    }

    /**
     * @param addedText 这次要写进笔记的内容
     * @param level     当前生效的提示档位
     * @param language  用户代码的语言：代码块没写语言时按它判断
     * @param known     用户自己写过的内容（编辑器里的代码、笔记原来的正文）
     * @return 越界时返回拒绝原因（会转告模型），不越界返回空
     */
    public static Optional<String> check(String addedText, int level, String language, String... known) {
        if (level >= HintLadder.SOLUTION_LEVEL || addedText == null || addedText.isBlank()) {
            return Optional.empty();
        }
        String knownText = known == null ? ""
                : Arrays.stream(known).filter(Objects::nonNull).collect(Collectors.joining("\n"));
        StringBuilder block = null;
        String blockLanguage = language;
        for (String line : addedText.replace("\r\n", "\n").split("\n", -1)) {
            Matcher fence = FENCE.matcher(line);
            if (fence.find()) {
                if (block == null) {
                    block = new StringBuilder();
                    blockLanguage = language(fence.group(2), language);
                } else {
                    Optional<String> logic = EditClassifier.firstLogicLine(block.toString(), blockLanguage, knownText);
                    if (logic.isPresent()) {
                        return rejection(logic.get());
                    }
                    block = null;
                }
                continue;
            }
            if (block != null) {
                block.append(line).append('\n');
            }
        }
        // 没写结尾的代码块也算代码
        if (block != null) {
            return EditClassifier.firstLogicLine(block.toString(), blockLanguage, knownText).flatMap(NoteContentPolicy::rejection);
        }
        return Optional.empty();
    }

    private static String language(String fenceLanguage, String fallback) {
        if (StringUtils.isBlank(fenceLanguage)) {
            return fallback;
        }
        String name = fenceLanguage.toLowerCase(Locale.ROOT);
        return LANGUAGE_ALIASES.getOrDefault(name, name);
    }

    private static Optional<String> rejection(String line) {
        return Optional.of("还没到「看答案」，笔记里不能写解题代码（" + StringUtils.abbreviate(line, LINE_PREVIEW_CHARS)
                + "）。思路和步骤用文字记；用户自己的代码可以原样收录");
    }
}
