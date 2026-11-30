package com.hjl.oj.companion.note;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class NoteContentPolicyTest {

    private static final String SOLUTION = """
            思路：哈希表
            ```java
            Map<Integer, Integer> seen = new HashMap<>();
            for (int i = 0; i < nums.length; i++) {
                if (seen.containsKey(target - nums[i])) {
                    return new int[]{seen.get(target - nums[i]), i};
                }
                seen.put(nums[i], i);
            }
            ```""";

    @Test
    void solutionCodeIsRejectedBeforeTheAnswerLevel() {
        String reason = NoteContentPolicy.check(SOLUTION, 2, "java").orElseThrow();
        assertTrue(reason.contains("看答案") && reason.contains("for (int i = 0;"));
        assertTrue(NoteContentPolicy.check(SOLUTION, 3, "java").isEmpty());
    }

    @Test
    void textAndSkeletonCodeAreAllowed() {
        assertTrue(NoteContentPolicy.check("先排序，再用两个指针从两头往中间走", 0, "java").isEmpty());
        assertTrue(NoteContentPolicy.check("```\nlong sum = 0;\n}\n}\n}\n```", 0, "java").isEmpty());
        assertTrue(NoteContentPolicy.check("```python\ndef solve(nums):\n    pass\n```", 1, "java").isEmpty());
    }

    @Test
    void theUsersOwnCodeCanBeCopiedIn() {
        String userCode = SOLUTION.lines().filter(line -> !line.startsWith("```") && !line.startsWith("思路"))
                .reduce("", (a, b) -> a + b + "\n");
        assertTrue(NoteContentPolicy.check(SOLUTION, 0, "java", userCode).isEmpty());
        // 笔记原来就有的代码也一样
        assertTrue(NoteContentPolicy.check(SOLUTION, 0, "java", "", userCode).isEmpty());
    }

    @Test
    void theFenceLanguageWinsAndAnUnclosedFenceStillCountsAsCode() {
        assertTrue(NoteContentPolicy.check("```py\nfor i in range(n):\n    total += i", 2, "java").isPresent());
        assertTrue(NoteContentPolicy.check("```\nfor i in range(n):", 2, "python").isPresent());
    }
}
