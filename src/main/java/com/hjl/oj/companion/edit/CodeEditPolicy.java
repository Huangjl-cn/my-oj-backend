package com.hjl.oj.companion.edit;

import com.hjl.oj.companion.hint.EditPermission;
import com.hjl.oj.companion.hint.HintLadder;
import org.apache.commons.lang3.StringUtils;

import java.util.Optional;

/**
 * 按改代码权限校验一处修改：用 {@link EditClassifier} 按内容判断改的是什么，再看当前档位允不允许。不数行数。
 */
public final class CodeEditPolicy {

    /**
     * 超过这个行数的修改不做逐行比对，非「不限」权限下直接拒绝
     */
    static final int MAX_DIFF_LINES = 400;

    private static final int LINE_PREVIEW_CHARS = 60;

    private CodeEditPolicy() {
    }

    /**
     * @param reason        越界原因，转告模型
     * @param requiredLevel 能做这处修改的最低档位
     * @param need          给用户看的几个字：这处修改要做什么，如「写解题逻辑」
     */
    public record Rejection(String reason, int requiredLevel, String need) {
    }

    /**
     * @param before 修改前的整份代码
     * @param after  修改后的整份代码
     * @return 越界时返回拒绝原因，不越界返回空
     */
    public static Optional<Rejection> check(String oldText, String newText, EditPermission permission, String language,
                                            String before, String after) {
        if (permission == EditPermission.UNRESTRICTED) {
            return Optional.empty();
        }
        if (EditClassifier.lines(oldText).size() > MAX_DIFF_LINES || EditClassifier.lines(newText).size() > MAX_DIFF_LINES) {
            return Optional.of(new Rejection("这处修改太大，拆成几处改，或改用文字说明", HintLadder.SOLUTION_LEVEL, "大段改代码"));
        }
        EditClassifier.Result result = EditClassifier.classify(oldText, newText, language, before, after);
        if (permission.allows(result.kind())) {
            return Optional.empty();
        }
        int level = HintLadder.requiredLevel(result.kind());
        String title = HintLadder.title(level);
        String reason = result.kind() == EditKind.LOGIC && result.line() != null
                ? "这处包含解题逻辑（" + StringUtils.abbreviate(result.line(), LINE_PREVIEW_CHARS) + "），要到「" + title + "」才能写"
                : "当前档位不改代码，" + result.kind().getText() + "要到「" + title + "」";
        return Optional.of(new Rejection(reason, level, result.kind().getText()));
    }
}
