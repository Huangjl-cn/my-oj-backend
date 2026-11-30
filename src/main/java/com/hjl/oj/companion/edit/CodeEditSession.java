package com.hjl.oj.companion.edit;

import com.hjl.oj.companion.diff.LineDiff;
import com.hjl.oj.companion.hint.EditPermission;
import com.hjl.oj.companion.hint.HintLadder;
import com.hjl.oj.companion.hint.LevelSuggestion;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 一次请求内的代码修改会话：针对请求带上来的代码快照记录修改，不直接改用户的编辑器。
 *
 * <p>每处修改要求原文在当前工作副本中唯一匹配，并按改代码权限校验（按内容判断改的是什么，见 CodeEditPolicy）；返回给模型的都是可读的结果说明，
 * 失败时模型可以据此调整后重试。
 */
public class CodeEditSession {

    static final int MAX_EDITS_PER_TURN = 10;

    /**
     * 模型偶尔会把展示用的行号前缀（如 "12| "）一起抄进原文
     */
    private static final Pattern LINE_NUMBER_PREFIX = Pattern.compile("(?m)^\\s*\\d+\\| ?");

    private final String baseHash;

    /**
     * 请求带上来的用户代码：原样挪动其中的行不算新写
     */
    private final String original;

    private final String language;

    private final EditPermission permission;

    private final List<CodeEdit> edits = new ArrayList<>();

    private String workingCode;

    /**
     * 被档位拦下的修改里，要求最高的那一次
     */
    private CodeEditPolicy.Rejection strongestRejection;

    /**
     * 被档位拦下时当场记一笔调档建议，回答结束时交给前端出「调到这一档」的按钮；不需要时为空
     */
    private final LevelSuggestion suggestion;

    public CodeEditSession(String code, String language, EditPermission permission) {
        this(code, language, permission, null);
    }

    /**
     * @param suggestion 修改被档位拦下时记调档建议，可为空
     */
    public CodeEditSession(String code, String language, EditPermission permission, LevelSuggestion suggestion) {
        this.suggestion = suggestion;
        String original = code == null ? "" : code;
        this.baseHash = sha256(original);
        this.original = normalize(original);
        this.workingCode = this.original;
        this.language = language;
        this.permission = permission;
    }

    public EditPermission permission() {
        return permission;
    }

    public synchronized String replace(String oldText, String newText, String reason) {
        if (edits.size() >= MAX_EDITS_PER_TURN) {
            return "修改失败：这一轮的修改已经达到 " + MAX_EDITS_PER_TURN + " 处上限";
        }
        if (oldText == null || oldText.isEmpty()) {
            return "修改失败：原文不能为空。要在某处插入内容，请把插入点所在的那一行作为原文，连同新内容一起替换";
        }
        String target = normalize(oldText);
        String replacement = normalize(newText == null ? "" : newText);
        int occurrences = countOccurrences(workingCode, target);
        if (occurrences == 0) {
            String withoutLineNumbers = LINE_NUMBER_PREFIX.matcher(target).replaceAll("");
            if (!withoutLineNumbers.equals(target) && countOccurrences(workingCode, withoutLineNumbers) == 1) {
                target = withoutLineNumbers;
                replacement = LINE_NUMBER_PREFIX.matcher(replacement).replaceAll("");
                occurrences = 1;
            }
        }
        if (occurrences == 0) {
            return "修改失败：在用户代码里没找到这段原文。请从代码中原样复制（不要带行号前缀，注意缩进）";
        }
        if (occurrences > 1) {
            return "修改失败：这段原文在代码里出现了 " + occurrences + " 次，请多带几行上下文让它唯一";
        }
        if (target.equals(replacement)) {
            return "修改失败：新内容和原文一样";
        }
        int index = workingCode.indexOf(target);
        String after = workingCode.substring(0, index) + replacement + workingCode.substring(index + target.length());
        Optional<CodeEditPolicy.Rejection> rejection = CodeEditPolicy.check(target, replacement, permission, language,
                original, after);
        if (rejection.isPresent()) {
            remember(rejection.get());
            return "修改被拒绝：" + rejection.get().reason() + "。界面上已经给用户放了调档按钮，用一句话告诉他，不要换个写法重试";
        }
        int startLine = lineNumberAt(workingCode, index);
        LineDiff diff = replaceDiff(workingCode, index, target.length(), replacement);
        workingCode = after;
        edits.add(new CodeEdit(CodeEdit.KIND_REPLACE, target, replacement, startLine, reason, diff));
        return "已记录修改（第 " + startLine + " 行起），用户预览后点「接受」或「拒绝」";
    }

    public synchronized String rewrite(String newCode, String reason) {
        if (permission != EditPermission.UNRESTRICTED) {
            String title = HintLadder.title(HintLadder.SOLUTION_LEVEL);
            remember(new CodeEditPolicy.Rejection("整体替换要到「" + title + "」", HintLadder.SOLUTION_LEVEL, "整体替换代码"));
            return "修改被拒绝：整体替换要到「" + title + "」";
        }
        if (newCode == null || newCode.isBlank()) {
            return "修改失败：新代码不能为空";
        }
        String before = workingCode;
        workingCode = normalize(newCode);
        edits.add(new CodeEdit(CodeEdit.KIND_REWRITE, null, workingCode, 1, reason,
                LineDiff.between(before, workingCode, 1)));
        return "已记录整体替换，用户预览后点「接受」或「拒绝」";
    }

    /**
     * 被档位拦下的修改里要求最高的那一次，没有为空
     */
    public synchronized Optional<CodeEditPolicy.Rejection> rejection() {
        return Optional.ofNullable(strongestRejection);
    }

    private void remember(CodeEditPolicy.Rejection rejection) {
        if (strongestRejection == null || rejection.requiredLevel() > strongestRejection.requiredLevel()) {
            strongestRejection = rejection;
        }
        if (suggestion != null) {
            suggestion.offer(rejection.requiredLevel(), rejection.need());
        }
    }

    public synchronized Optional<CodeEditProposal> proposal() {
        if (edits.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new CodeEditProposal(baseHash, List.copyOf(edits), workingCode, CodeEditProposal.PENDING));
    }

    /**
     * 一处局部替换按整行比较：取被替换原文所在的整行，前后再各带几行上下文
     */
    static LineDiff replaceDiff(String code, int index, int length, String replacement) {
        int end = index + length;
        int from = lineStart(code, index);
        for (int i = 0; i < LineDiff.CONTEXT && from > 0; i++) {
            from = lineStart(code, from - 1);
        }
        // 原文以换行结尾时已经停在下一行开头，否则补到所在行的末尾
        int to = length > 0 && code.charAt(end - 1) == '\n' ? end : nextLineStart(code, end);
        for (int i = 0; i < LineDiff.CONTEXT && to < code.length(); i++) {
            to = nextLineStart(code, to);
        }
        String before = code.substring(from, to);
        String after = code.substring(from, index) + replacement + code.substring(end, to);
        return LineDiff.between(before, after, lineNumberAt(code, from));
    }

    private static int lineStart(String text, int index) {
        return text.lastIndexOf('\n', index - 1) + 1;
    }

    /**
     * index 所在那一行的下一行开头（包含行尾的换行）；已经是最后一行时返回文本长度
     */
    private static int nextLineStart(String text, int index) {
        int newline = text.indexOf('\n', index);
        return newline < 0 ? text.length() : newline + 1;
    }

    static String normalize(String text) {
        return text.replace("\r\n", "\n");
    }

    private static int countOccurrences(String text, String target) {
        int count = 0;
        for (int from = text.indexOf(target); from >= 0; from = text.indexOf(target, from + 1)) {
            count++;
        }
        return count;
    }

    private static int lineNumberAt(String text, int index) {
        int line = 1;
        for (int i = 0; i < index; i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    public static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JDK 缺少 SHA-256", e);
        }
    }
}
