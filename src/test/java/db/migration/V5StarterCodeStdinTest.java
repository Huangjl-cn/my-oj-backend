package db.migration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import com.hjl.oj.model.dto.question.JudgeValueDefinition;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import com.hjl.oj.utils.QuestionStarterCodeDefaults;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class V5StarterCodeStdinTest {

    private static JudgeCaseConfig config() {
        JudgeCaseConfig config = new JudgeCaseConfig();
        config.setInputDefinitions(List.of(parameter("nums", "INTEGER_ARRAY"), parameter("target", "INTEGER")));
        JudgeValueDefinition output = new JudgeValueDefinition();
        output.setType("INTEGER_ARRAY");
        config.setOutputDefinition(output);
        return config;
    }

    private static JudgeParameterDefinition parameter(String name, String type) {
        JudgeParameterDefinition definition = new JudgeParameterDefinition();
        definition.setName(name);
        definition.setType(type);
        return definition;
    }

    @Test
    void replacesUntouchedTemplatesOfEveryLanguage() throws Exception {
        JudgeCaseConfig config = config();
        String json = new ObjectMapper().writeValueAsString(config);
        for (QuestionSubmitLanguageEnum language : QuestionSubmitLanguageEnum.values()) {
            String legacy = LegacyArgsStarterCode.getDefaultStarterCode(language, config);

            Optional<String> replacement = V5__starter_code_stdin.replacement(legacy, language.getValue(), json);

            assertEquals(Optional.of(QuestionStarterCodeDefaults.getDefaultStarterCode(language, config)),
                    replacement, language.getValue());
            // 换行符不同（在 Windows 上编辑保存过）也算没改
            assertTrue(V5__starter_code_stdin.replacement(legacy.replace("\n", "\r\n"), language.getValue(), json)
                    .isPresent(), language.getValue());
        }
    }

    @Test
    void keepsEditedTemplatesAndAnythingItCannotRead() throws Exception {
        JudgeCaseConfig config = config();
        String json = new ObjectMapper().writeValueAsString(config);
        String legacy = LegacyArgsStarterCode.getDefaultStarterCode(QuestionSubmitLanguageEnum.JAVA, config);

        assertTrue(V5__starter_code_stdin.replacement(legacy + "// 我的思路\n", "java", json).isEmpty());
        assertTrue(V5__starter_code_stdin.replacement(legacy, "ruby", json).isEmpty());
        assertTrue(V5__starter_code_stdin.replacement(legacy, "java", "{not json").isEmpty());
        assertTrue(V5__starter_code_stdin.replacement(null, "java", json).isEmpty());
    }

    @Test
    void questionsWithoutJudgeCasesUseTheDefaultInput() {
        String legacy = LegacyArgsStarterCode.getDefaultStarterCode(QuestionSubmitLanguageEnum.PYTHON, null);

        assertEquals(Optional.of(QuestionStarterCodeDefaults.getDefaultStarterCode(QuestionSubmitLanguageEnum.PYTHON, null)),
                V5__starter_code_stdin.replacement(legacy, "python", null));
    }
}
