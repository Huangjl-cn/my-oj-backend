package com.hjl.oj.companion.hint;

import com.hjl.oj.companion.edit.EditKind;
import com.hjl.oj.model.enums.HintModeEnum;
import com.hjl.oj.model.enums.HintTrackEnum;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HintLadderTest {

    @Test
    void fourNamedLevelsWithRulesForBothTracks() {
        List<HintStep> steps = HintLadder.steps();
        assertEquals(List.of("不插手", "搭把手", "手把手", "看答案"), steps.stream().map(HintStep::title).toList());
        for (int level = 0; level < steps.size(); level++) {
            HintStep step = steps.get(level);
            assertEquals(level, step.level());
            assertFalse(step.description().isBlank() || step.codeScope().isBlank());
            for (HintTrackEnum track : HintTrackEnum.values()) {
                assertFalse(step.rule(track).isBlank());
            }
        }
        assertTrue(HintLadder.step(2).rule(HintTrackEnum.BUG).contains("反例"));
        assertTrue(HintLadder.step(2).rule(HintTrackEnum.IDEA).contains("算法"));
        assertEquals(1, HintLadder.DEFAULT_LEVEL);
    }

    @Test
    void eachLevelAllowsMoreKindsOfEdits() {
        assertEquals(EditPermission.NONE, HintLadder.editPermission(0));
        assertEquals(EditPermission.SKELETON, HintLadder.editPermission(1));
        assertEquals(EditPermission.IMPLEMENT, HintLadder.editPermission(2));
        assertEquals(EditPermission.UNRESTRICTED, HintLadder.editPermission(3));

        assertEquals(1, HintLadder.requiredLevel(EditKind.SYNTAX));
        assertEquals(1, HintLadder.requiredLevel(EditKind.SKELETON));
        assertEquals(2, HintLadder.requiredLevel(EditKind.LOGIC));
        assertFalse(EditPermission.SKELETON.allows(EditKind.LOGIC));
        assertTrue(EditPermission.IMPLEMENT.allows(EditKind.LOGIC));
    }

    @Test
    void directModeActsAsTheAnswerLevel() {
        HintState state = new HintState(HintTrackEnum.BUG, 1, HintModeEnum.DIRECT);

        assertEquals(HintLadder.SOLUTION_LEVEL, state.effectiveLevel());
        assertEquals(EditPermission.UNRESTRICTED, state.editPermission());
        assertEquals(1, new HintState(HintTrackEnum.BUG, 1, HintModeEnum.GUIDED).effectiveLevel());
    }

    @Test
    void levelsAreClampedAndParsedByName() {
        assertEquals(0, HintLadder.clamp(-3));
        assertEquals(3, HintLadder.clamp(9));
        assertEquals("看答案", HintLadder.title(99));
        assertEquals(Optional.of(2), HintLadder.parse("「手把手」"));
        assertEquals(Optional.of(1), HintLadder.parse("1"));
        assertEquals(Optional.empty(), HintLadder.parse("点关键"));
    }

    @Test
    void promptDescribesBothTracksAndCodeUnderEveryLevel() {
        String prompt = HintLadder.describeForPrompt();

        assertTrue(prompt.contains("找思路（IDEA）") && prompt.contains("找 bug（BUG）"));
        assertTrue(prompt.contains("「不插手」") && prompt.contains("「看答案」"));
        assertEquals(4, prompt.split("改代码：", -1).length - 1);
    }

    @Test
    void stateDescriptionUsesTheRuleOfTheJudgedTrack() {
        String idea = new HintState(HintTrackEnum.IDEA, 1, HintModeEnum.GUIDED).describe();
        String bug = new HintState(HintTrackEnum.BUG, 1, HintModeEnum.GUIDED).describe();

        assertTrue(idea.contains("「搭把手」") && idea.contains("关键观察"));
        assertTrue(bug.contains("「搭把手」") && bug.contains("大致在哪段代码"));
        assertTrue(idea.contains("搭框架") && idea.contains("不写解题逻辑"));
        assertTrue(new HintState(HintTrackEnum.IDEA, 0, HintModeEnum.DIRECT).describe().contains("有问必答"));
    }
}
