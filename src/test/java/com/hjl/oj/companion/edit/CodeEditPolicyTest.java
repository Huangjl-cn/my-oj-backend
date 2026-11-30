package com.hjl.oj.companion.edit;

import com.hjl.oj.companion.hint.EditPermission;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodeEditPolicyTest {

    private static final String JAVA = "java";

    private static final String MAIN = "public static void main(String[] args) {";

    private static final String FUNCTION = "static long solve(int a, int b) {\n    return 0L;\n}\n\n" + MAIN;

    private static final String BODY = "return 0L;";

    private static final String SOLUTION = "long sum = (long) a + b;\nfor (int i = 0; i < 3; i++) {\n    sum += i;\n}\n"
            + "return sum;";

    @Test
    void handsOffChangesNothing() {
        Optional<CodeEditPolicy.Rejection> rejection = check(MAIN, FUNCTION, EditPermission.NONE);

        assertEquals(1, rejection.orElseThrow().requiredLevel());
        assertTrue(rejection.get().reason().contains("「搭把手」"));
        assertTrue(check("int a = 1", "int a = 1;", EditPermission.NONE).isPresent());
    }

    @Test
    void helpingOutBuildsTheSkeletonButWritesNoLogic() {
        assertTrue(check(MAIN, FUNCTION, EditPermission.SKELETON).isEmpty());
        assertTrue(check("int a = 1", "int a = 1;", EditPermission.SKELETON).isEmpty());
        assertTrue(check(MAIN, "// 先想想 a + b 会不会溢出\n" + MAIN, EditPermission.SKELETON).isEmpty());

        CodeEditPolicy.Rejection rejection = check(BODY, SOLUTION, EditPermission.SKELETON).orElseThrow();
        assertEquals(2, rejection.requiredLevel());
        assertEquals("写解题逻辑", rejection.need());
        assertTrue(rejection.reason().contains("long sum = (long) a + b;") && rejection.reason().contains("「手把手」"));
    }

    @Test
    void handHoldingWritesTheNamedPartHoweverLong() {
        StringBuilder longBody = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            longBody.append("if (a > ").append(i).append(") {\n    a -= ").append(i).append(";\n}\n");
        }
        assertTrue(check(BODY, SOLUTION, EditPermission.IMPLEMENT).isEmpty());
        assertTrue(check(BODY, longBody + BODY, EditPermission.IMPLEMENT).isEmpty());
    }

    @Test
    void hugeEditsNeedTheAnswerLevel() {
        String huge = "x = 1;\n".repeat(CodeEditPolicy.MAX_DIFF_LINES + 1);

        assertEquals(3, check(BODY, huge, EditPermission.IMPLEMENT).orElseThrow().requiredLevel());
        assertTrue(check(BODY, huge, EditPermission.UNRESTRICTED).isEmpty());
    }

    private static Optional<CodeEditPolicy.Rejection> check(String oldText, String newText, EditPermission permission) {
        return CodeEditPolicy.check(oldText, newText, permission, JAVA, oldText, newText);
    }
}
