package com.hjl.oj.companion.assistant;

import com.hjl.oj.ai.model.ThinkingEffort;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CompanionAssistantFactoryThinkingTest {

    @Test
    void chatHintAndCompactionFollowTheUsersChoice() {
        for (String purpose : new String[]{CompanionPurpose.CHAT, CompanionPurpose.HINT, CompanionPurpose.COMPACTION}) {
            assertEquals(ThinkingEffort.HIGH, CompanionAssistantFactory.thinkingFor(purpose, ThinkingEffort.HIGH));
            assertEquals(ThinkingEffort.NONE, CompanionAssistantFactory.thinkingFor(purpose, ThinkingEffort.NONE));
        }
    }

    @Test
    void reactionsNeverThinkAndTheAnswerAlwaysDoes() {
        assertEquals(ThinkingEffort.NONE, CompanionAssistantFactory.thinkingFor(CompanionPurpose.REACTION, ThinkingEffort.MAX));
        assertEquals(ThinkingEffort.HIGH, CompanionAssistantFactory.thinkingFor(CompanionPurpose.SOLUTION, ThinkingEffort.NONE));
        assertEquals(ThinkingEffort.LOW, CompanionAssistantFactory.thinkingFor(CompanionPurpose.SOLUTION, ThinkingEffort.LOW));
    }
}
