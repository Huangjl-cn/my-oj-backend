package com.hjl.oj.companion.edit;

import com.hjl.oj.companion.diff.DiffLine;
import com.hjl.oj.companion.diff.LineDiff;
import com.hjl.oj.companion.hint.EditPermission;
import com.hjl.oj.companion.hint.LevelSuggestion;
import com.hjl.oj.model.vo.LevelSuggestionVO;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodeEditSessionTest {

    private static final String CODE = "public class Main {\r\n    int a = 1\r\n    int b = 2;\r\n}\r\n";

    @Test
    void replacesUniqueTextAndProducesProposal() {
        CodeEditSession session = new CodeEditSession(CODE, "java", EditPermission.SKELETON);

        String result = session.replace("int a = 1", "int a = 1;", "补上分号");

        assertTrue(result.startsWith("已记录"), result);
        CodeEditProposal proposal = session.proposal().orElseThrow();
        assertEquals(CodeEditSession.sha256(CODE), proposal.baseHash());
        assertEquals("public class Main {\n    int a = 1;\n    int b = 2;\n}\n", proposal.resultCode());
        assertEquals(2, proposal.edits().get(0).startLine());
        assertEquals("补上分号", proposal.edits().get(0).reason());
        assertEquals(CodeEditProposal.PENDING, proposal.status());
    }

    @Test
    void eachReplaceComparesWholeLinesWithContext() {
        String code = "a\nb\nc\nd\n    int x = 1\ne\nf\ng\nh\n";
        CodeEditSession session = new CodeEditSession(code, "java", EditPermission.SKELETON);

        // 只替换了一行里的一部分，比较的是整行，前后各带 3 行
        session.replace("int x = 1", "int x = 1;", "补分号");

        LineDiff diff = session.proposal().orElseThrow().edits().get(0).diff();
        assertEquals(1, diff.added());
        assertEquals(1, diff.removed());
        List<DiffLine> lines = diff.lines();
        assertEquals(new DiffLine(DiffLine.KEEP, 2, 2, "b"), lines.get(0));
        assertEquals(new DiffLine(DiffLine.DEL, 5, null, "    int x = 1"), lines.get(3));
        assertEquals(new DiffLine(DiffLine.ADD, null, 5, "    int x = 1;"), lines.get(4));
        assertEquals(new DiffLine(DiffLine.KEEP, 8, 8, "g"), lines.get(lines.size() - 1));
    }

    @Test
    void replacingWholeLinesAtTheEdgesOfTheCode() {
        CodeEditSession session = new CodeEditSession("first\nsecond\nlast", "python", EditPermission.UNRESTRICTED);

        session.replace("first\n", "", "删掉第一行");
        session.replace("last", "end", "改最后一行");

        List<CodeEdit> edits = session.proposal().orElseThrow().edits();
        assertEquals(List.of(new DiffLine(DiffLine.DEL, 1, null, "first"), new DiffLine(DiffLine.KEEP, 2, 1, "second"),
                new DiffLine(DiffLine.KEEP, 3, 2, "last")), edits.get(0).diff().lines());
        LineDiff last = edits.get(1).diff();
        assertEquals(1, last.added());
        assertEquals(new DiffLine(DiffLine.ADD, null, 2, "end"), last.lines().get(last.lines().size() - 1));
    }

    @Test
    void rejectsMissingAndAmbiguousText() {
        CodeEditSession session = new CodeEditSession("x = 1\nx = 1\n", "python", EditPermission.UNRESTRICTED);

        assertTrue(session.replace("y = 2", "y = 3", "").startsWith("修改失败"));
        assertTrue(session.replace("x = 1", "x = 2", "").contains("出现了 2 次"));
        assertTrue(session.proposal().isEmpty());
    }

    @Test
    void stripsLineNumberPrefixesCopiedFromPrompt() {
        CodeEditSession session = new CodeEditSession(CODE, "java", EditPermission.SKELETON);

        String result = session.replace("2|     int a = 1", "2|     int a = 1;", "补分号");

        assertTrue(result.startsWith("已记录"), result);
        assertTrue(session.proposal().orElseThrow().resultCode().contains("int a = 1;"));
    }

    @Test
    void enforcesPermissionForEachEdit() {
        CodeEditSession session = new CodeEditSession(CODE, "java", EditPermission.SKELETON);

        String result = session.replace("    int b = 2;", "    int b = 2;\n    for (int i = 0; i < b; i++) a += i;\n    a *= 2;", "");

        assertTrue(result.startsWith("修改被拒绝") && result.contains("「手把手」"), result);
        assertTrue(session.proposal().isEmpty());
        // 记下要调到哪一档，回答结束时给前端出按钮
        assertEquals(2, session.rejection().orElseThrow().requiredLevel());
    }

    @Test
    void aRefusedEditLeavesALevelSuggestionRightAway() {
        LevelSuggestion suggestion = new LevelSuggestion(1);
        CodeEditSession session = new CodeEditSession(CODE, "java", EditPermission.SKELETON, suggestion);

        session.replace("    int b = 2;", "    int b = 2;\n    for (int i = 0; i < b; i++) a += i;", "");

        LevelSuggestionVO vo = suggestion.toVO().orElseThrow();
        assertEquals(2, vo.getLevel());
        assertEquals("写解题逻辑", vo.getReason());
    }

    @Test
    void rewriteOnlyWhenUnrestricted() {
        CodeEditSession handHolding = new CodeEditSession(CODE, "java", EditPermission.IMPLEMENT);
        assertTrue(handHolding.rewrite("new code", "").startsWith("修改被拒绝"));
        assertEquals(3, handHolding.rejection().orElseThrow().requiredLevel());

        CodeEditSession unrestricted = new CodeEditSession(CODE, "java", EditPermission.UNRESTRICTED);
        assertTrue(unrestricted.rewrite("new code\r\n", "参考代码").startsWith("已记录"));
        CodeEditProposal proposal = unrestricted.proposal().orElseThrow();
        assertEquals("new code\n", proposal.resultCode());
        assertEquals(CodeEdit.KIND_REWRITE, proposal.edits().get(0).kind());
        // 整体替换和原来的整份代码比
        assertEquals(1, proposal.edits().get(0).diff().added());
        assertEquals(4, proposal.edits().get(0).diff().removed());
    }

    @Test
    void limitsEditsPerTurn() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < CodeEditSession.MAX_EDITS_PER_TURN + 2; i++) {
            code.append("v").append(i).append(" = 0\n");
        }
        CodeEditSession session = new CodeEditSession(code.toString(), "python", EditPermission.UNRESTRICTED);
        for (int i = 0; i < CodeEditSession.MAX_EDITS_PER_TURN; i++) {
            assertTrue(session.replace("v" + i + " = 0", "v" + i + " = 1", "").startsWith("已记录"));
        }

        assertTrue(session.replace("v11 = 0", "v11 = 1", "").contains("上限"));
    }
}
