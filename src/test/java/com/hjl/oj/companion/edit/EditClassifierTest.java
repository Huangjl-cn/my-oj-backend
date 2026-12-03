package com.hjl.oj.companion.edit;

import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import com.hjl.oj.model.enums.JudgeValueTypeEnum;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import com.hjl.oj.utils.QuestionStarterCodeDefaults;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EditClassifierTest {

    /**
     * 题目模板：main 里解析参数，留一句 // Write your solution here.
     */
    private static final String JAVA_TEMPLATE = """
            import com.google.gson.Gson;
            import java.util.*;

            public class Main {
                private static final Gson JSON = new Gson();

                public static void main(String[] args) {
                    // args[0] -> aInput0
                    int aInput0 = Integer.parseInt(args[0]);
                    // args[1] -> bInput1
                    int bInput1 = Integer.parseInt(args[1]);

                    // Write your solution here.
                    long answer = 0L;
                    System.out.print(JSON.toJson(answer));
                }
            }
            """;

    // region 框架：哪个档位都能做

    @Test
    void anEmptyFunctionAndCallingItIsSkeleton() {
        String withFunction = replace(JAVA_TEMPLATE, "    public static void main(String[] args) {",
                "    static long solve(int a, int b) {\n        // 你的思路写在这里\n        return 0L;\n    }\n\n"
                        + "    public static void main(String[] args) {");
        assertEquals(EditKind.SKELETON, kind("java", JAVA_TEMPLATE, "    public static void main(String[] args) {",
                "    static long solve(int a, int b) {\n        // 你的思路写在这里\n        return 0L;\n    }\n\n"
                        + "    public static void main(String[] args) {"));

        String call = "        long answer = solve(aInput0, bInput1);";
        assertEquals(EditKind.SKELETON, kind("java", withFunction,
                "        // Write your solution here.\n        long answer = 0L;", call));
    }

    @Test
    void movingTheUsersOwnCodeIntoAFunctionIsSkeleton() {
        String before = """
                public class Main {
                    public static void main(String[] args) {
                        int n = Integer.parseInt(args[0]);
                        long total = 0;
                        for (int i = 1; i <= n; i++) {
                            total += i;
                        }
                        System.out.print(total);
                    }
                }
                """;
        String loop = "        long total = 0;\n        for (int i = 1; i <= n; i++) {\n            total += i;\n        }";
        String function = "    static long sum(int n) {\n" + loop + "\n        return total;\n    }\n\n"
                + "    public static void main(String[] args) {";
        assertEquals(EditKind.SKELETON, kind("java", before, "    public static void main(String[] args) {", function));

        String withFunction = replace(before, "    public static void main(String[] args) {", function);
        assertEquals(EditKind.SKELETON, kind("java", withFunction,
                loop + "\n        System.out.print(total);", "        System.out.print(sum(n));"));
    }

    @Test
    void readingInputAndDebugPrintsAreSkeleton() {
        assertEquals(EditKind.SKELETON, added("java", "Scanner sc = new Scanner(System.in);\nint n = sc.nextInt();"));
        assertEquals(EditKind.SKELETON, added("java", "System.out.println(\"mid = \" + mid);"));
        assertEquals(EditKind.SKELETON, added("python", "a = list(map(int, input().split()))\nprint(a)"));
        assertEquals(EditKind.SKELETON, added("cpp", "ios::sync_with_stdio(false);\nint n; cin >> n;"));
        assertEquals(EditKind.SKELETON, added("cpp", "auto grid = oj::read<std::vector<std::string>>();\noj::write(grid);"));
        assertEquals(EditKind.SKELETON, added("cpp", "TreeNode* root = oj::read<TreeNode*>();"));
        assertEquals(EditKind.SKELETON, added("cpp", "TreeNode* node;\nListNode *prev;"));
        assertEquals(EditKind.SKELETON, added("java", "private static final Gson JSON = Json.gson();"));
        assertEquals(EditKind.SKELETON, added("javascript", "const { ListNode, TreeNode } = require(\"oj\");"));
        assertEquals(EditKind.SKELETON, added("go", "type TreeNode = oj.TreeNode"));
        assertEquals(EditKind.SKELETON, added("go", "var root *TreeNode\nvar nodes []*TreeNode"));
        assertEquals(EditKind.SKELETON, added("go", "var n int\nfmt.Scan(&n)\nm := make(map[int]int)"));
    }

    @Test
    void signaturesAndPlaceholdersInEachLanguageAreSkeleton() {
        assertEquals(EditKind.SKELETON, added("cpp",
                "#include <bits/stdc++.h>\nusing namespace std;\nvector<int> twoSum(vector<int>& nums, int target) {\n"
                        + "    return {};\n}\nint main() {\n    return 0;\n}"));
        assertEquals(EditKind.SKELETON, added("python",
                "def two_sum(nums: List[int], target: int) -> List[int]:\n    n = len(nums)\n    return []\n\n"
                        + "if __name__ == \"__main__\":\n    main()"));
        assertEquals(EditKind.SKELETON, added("go",
                "package main\n\nimport \"fmt\"\n\nfunc twoSum(nums []int, target int) []int {\n\treturn nil\n}"));
        assertEquals(EditKind.SKELETON, added("javascript",
                "function twoSum(nums, target) {\n  return [];\n}\n"
                        + "console.log(JSON.stringify(twoSum(nums, target)));"));
    }

    // endregion

    // region 解题逻辑：手把手才能写

    @Test
    void aFunctionBodyIsLogicAndTheFirstLogicLineIsReported() {
        EditClassifier.Result result = EditClassifier.classify("        // 你的思路写在这里\n        return 0L;",
                "        long sum = (long) a + b;\n        if (sum > Integer.MAX_VALUE) {\n            return sum;\n        }\n"
                        + "        return sum;", "java", JAVA_TEMPLATE, JAVA_TEMPLATE);
        assertEquals(EditKind.LOGIC, result.kind());
        assertEquals("long sum = (long) a + b;", result.line());
    }

    @Test
    void loopsBranchesArithmeticAndLibraryCallsAreLogic() {
        assertEquals(EditKind.LOGIC, added("python", "return sum(nums)"));
        assertEquals(EditKind.LOGIC, added("python", "seen = {x for x in nums}"));
        assertEquals(EditKind.LOGIC, added("cpp", "sort(nums.begin(), nums.end());"));
        assertEquals(EditKind.LOGIC, added("cpp", "cout << a + b << endl;"));
        assertEquals(EditKind.LOGIC, added("go", "for i, x := range nums {"));
        assertEquals(EditKind.LOGIC, added("javascript", "return nums.map(x => x * 2);"));
        assertEquals(EditKind.LOGIC, added("java", "System.out.println(a + b);"));
        assertEquals(EditKind.LOGIC, added("java", "count += 1;"));
        assertEquals(EditKind.LOGIC, added("java", "dp[0][0] = 1;"));
    }

    @Test
    void changingAnOperatorOrDeletingTheUsersLogicIsLogic() {
        String loop = "for (int i = 0; i <= n; i++) {";
        assertEquals(EditKind.LOGIC, kind("java", loop, loop, "for (int i = 0; i < n; i++) {"));
        assertEquals(EditKind.LOGIC, kind("java", "total += i;\nreturn total;", "total += i;\nreturn total;", "return total;"));
    }

    // endregion

    // region 修语法、批注

    @Test
    void punctuationAndTyposAreSyntax() {
        assertEquals(EditKind.SYNTAX, kind("java", "int a = 1", "int a = 1", "int a = 1;"));
        assertEquals(EditKind.SYNTAX, kind("java", "", "Sytem.out.println(a);", "System.out.println(a);"));
        assertEquals(EditKind.SYNTAX, kind("java", "", "for (int i = 0; i < n; i++ {", "for (int i = 0; i < n; i++) {"));
        assertEquals(EditKind.SYNTAX, kind("java", "", "  return x;", "    return x;"));
        // 两个都是关键字：不算拼错
        assertEquals(EditKind.LOGIC, kind("python", "", "elif x:", "else x:"));
    }

    @Test
    void commentsAreAnnotations() {
        String loop = "for (int i = 1; i < n; i++) {";
        assertEquals(EditKind.ANNOTATION, kind("java", loop, loop, "// 这里从 1 开始，会漏掉第一个元素\n" + loop));
        assertEquals(EditKind.ANNOTATION, kind("java", "", "int mid = (left + right) / 2;",
                "int mid = (left + right) / 2; // left + right 可能溢出"));
        assertEquals(EditKind.ANNOTATION, kind("python", "", "x = 1", "# 先想想 x 的含义\nx = 1"));
        assertTrue(EditClassifier.isComment("# note", "python"));
        assertFalse(EditClassifier.isComment("#include <vector>", "cpp"));
        assertEquals("String s = \"a // b\";", EditClassifier.codePart("String s = \"a // b\"; // 注释", "java"));
    }

    // endregion

    @Test
    void notesReportTheFirstNewLogicLine() {
        String code = "Map<Integer, Integer> seen = new HashMap<>();\nfor (int i = 0; i < n; i++) {\n}";

        assertEquals("for (int i = 0; i < n; i++) {", EditClassifier.firstLogicLine(code, "java", "").orElseThrow());
        assertTrue(EditClassifier.firstLogicLine(code, "java", code).isEmpty());
    }

    /**
     * 在空白处新写一段：原文是一行占位注释（删掉注释不算改动）
     */
    private static EditKind added(String language, String newText) {
        return kind(language, "", "python".equals(language) ? "# TODO" : "// TODO", newText);
    }

    private static EditKind kind(String language, String before, String oldText, String newText) {
        String after = before.contains(oldText) && !oldText.isEmpty() ? replace(before, oldText, newText) : newText;
        return EditClassifier.classify(oldText, newText, language, before, after).kind();
    }

    private static String replace(String code, String target, String replacement) {
        return code.replace(target, replacement);
    }

    @Test
    void readingInputLikeTheStarterTemplatesIsSkeleton() {
        JudgeCaseConfig withInputs = new JudgeCaseConfig();
        withInputs.setInputDefinitions(Arrays.stream(JudgeValueTypeEnum.values())
                .map(type -> parameter(type.name().toLowerCase(), type.name()))
                .toList());
        JudgeCaseConfig withoutInputs = new JudgeCaseConfig();
        withoutInputs.setInputDefinitions(List.of());
        for (QuestionSubmitLanguageEnum language : QuestionSubmitLanguageEnum.values()) {
            String template = QuestionStarterCodeDefaults.getDefaultStarterCode(language, withInputs);
            // 只看读输入的那些行：没有输入的模板里已有的行（引入、输出答案）当作用户写过的
            String rest = QuestionStarterCodeDefaults.getDefaultStarterCode(language, withoutInputs);

            assertEquals(java.util.Optional.empty(), EditClassifier.firstLogicLine(template, language.getValue(), rest),
                    language.getValue());
        }
    }

    private static JudgeParameterDefinition parameter(String name, String type) {
        JudgeParameterDefinition definition = new JudgeParameterDefinition();
        definition.setName(name);
        definition.setType(type);
        return definition;
    }
}
