package com.hjl.oj.ai.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AiConfigTest {

    @Test
    void acceptsCompleteConfiguration() {
        assertDoesNotThrow(() -> AiConfig.validate(validProperties()));
    }

    @Test
    void missingModeFailsFast() {
        AiProperties properties = validProperties();
        properties.setMode(null);

        assertThrows(IllegalStateException.class, () -> AiConfig.validate(properties));
    }

    @Test
    void defaultModelMustBeConfigured() {
        AiProperties properties = validProperties();
        properties.getDeepseek().setDefaultModel("unknown-model");

        assertThrows(IllegalStateException.class, () -> AiConfig.validate(properties));
    }

    @Test
    void compactRatioMustBeBetweenZeroAndOne() {
        AiProperties properties = validProperties();
        properties.getCompanion().setCompactRatio(1.5);

        assertThrows(IllegalStateException.class, () -> AiConfig.validate(properties));
    }

    @Test
    void compactTokensAndSyncCallLimitMustBePositive() {
        AiProperties tokens = validProperties();
        tokens.getCompanion().setCompactTokens(0);
        AiProperties limit = validProperties();
        limit.setSyncCallLimit(0);

        assertThrows(IllegalStateException.class, () -> AiConfig.validate(tokens));
        assertThrows(IllegalStateException.class, () -> AiConfig.validate(limit));
    }

    @Test
    void compactionStartsAtWhicheverComesFirst() {
        AiProperties.Companion companion = new AiProperties.Companion();

        // 100 万窗口的 80% 是 80 万，6.4 万先到
        assertEquals(64_000, companion.compactThreshold(1_000_000, true));
        // 小窗口的模型按比例
        assertEquals(51_200, companion.compactThreshold(64_000, true));
    }

    @Test
    void withAutoCompactionOffOnlyTheNearlyFullLineIsLeft() {
        AiProperties.Companion companion = new AiProperties.Companion();

        assertEquals(800_000, companion.compactThreshold(1_000_000, false));
        assertEquals(51_200, companion.compactThreshold(64_000, false));
    }

    static AiProperties validProperties() {
        AiProperties properties = new AiProperties();
        properties.setMode(AiMode.MOCK);
        properties.getDeepseek().setBaseUrl("https://api.deepseek.com");
        properties.getDeepseek().setDefaultModel("deepseek-flash");
        AiProperties.ModelOption model = new AiProperties.ModelOption();
        model.setId("deepseek-flash");
        model.setDisplayName("DeepSeek Flash");
        model.setContextWindow(1_000_000);
        properties.getDeepseek().setModels(List.of(model));
        properties.getCompanion().setPersonaName("鸭鸭");
        return properties;
    }
}
