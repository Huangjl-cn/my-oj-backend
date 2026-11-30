package com.hjl.oj.companion.hint;

import com.hjl.oj.model.vo.LevelSuggestionVO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LevelSuggestionTest {

    @Test
    void suggestsOnlyHigherLevelsAndKeepsTheHighest() {
        LevelSuggestion suggestion = new LevelSuggestion(1);

        assertTrue(suggestion.suggest("搭把手", "加批注").contains("不用调"));
        assertTrue(suggestion.toVO().isEmpty());

        assertTrue(suggestion.suggest("手把手", "写这部分实现").contains("「调到手把手」"));
        suggestion.offer(2, "别的事");
        suggestion.offer(3, "整体替换代码");

        LevelSuggestionVO vo = suggestion.toVO().orElseThrow();
        assertEquals(3, vo.getLevel());
        assertEquals("看答案", vo.getTitle());
        assertEquals("整体替换代码", vo.getReason());
    }

    @Test
    void unknownLevelNamesAreRejected() {
        LevelSuggestion suggestion = new LevelSuggestion(0);

        assertTrue(suggestion.suggest("给步骤", "x").contains("只能是"));
        assertTrue(suggestion.toVO().isEmpty());
    }

    @Test
    void longReasonsAreShortened() {
        LevelSuggestion suggestion = new LevelSuggestion(0);
        suggestion.offer(1, "很".repeat(100));

        assertTrue(suggestion.toVO().orElseThrow().getReason().length() <= LevelSuggestion.MAX_REASON_CHARS);
    }
}
