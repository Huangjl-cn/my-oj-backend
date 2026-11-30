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
    void aReplyThatTalksAboutRaisingTheLevelStillGetsTheButton() {
        LevelSuggestion named = new LevelSuggestion(1);
        named.offerFromText("这个要调到「手把手」才能改，点一下就行");
        assertEquals(2, named.toVO().orElseThrow().getLevel());

        LevelSuggestion vague = new LevelSuggestion(1);
        vague.offerFromText("再往细了说就超档了，要的话我把档位调一下。");
        assertEquals(2, vague.toVO().orElseThrow().getLevel());

        LevelSuggestion lower = new LevelSuggestion(2);
        lower.offerFromText("你也可以调到「搭把手」自己多想想");
        assertTrue(lower.toVO().isEmpty());

        // 模型已经调用过 suggestLevel：以它为准
        LevelSuggestion called = new LevelSuggestion(0);
        called.suggest("搭把手", "搭框架");
        called.offerFromText("要调到「看答案」");
        assertEquals(1, called.toVO().orElseThrow().getLevel());
    }

    @Test
    void longReasonsAreShortened() {
        LevelSuggestion suggestion = new LevelSuggestion(0);
        suggestion.offer(1, "很".repeat(100));

        assertTrue(suggestion.toVO().orElseThrow().getReason().length() <= LevelSuggestion.MAX_REASON_CHARS);
    }
}
