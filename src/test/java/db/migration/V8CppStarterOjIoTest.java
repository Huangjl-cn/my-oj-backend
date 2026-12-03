package db.migration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import com.hjl.oj.model.dto.question.JudgeValueDefinition;
import com.hjl.oj.model.enums.JudgeValueTypeEnum;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import com.hjl.oj.utils.QuestionStarterCodeDefaults;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class V8CppStarterOjIoTest {

    /**
     * 那时候只有这 8 种值类型
     */
    private static final List<JudgeValueTypeEnum> TYPES_AT_THE_TIME = List.of(
            JudgeValueTypeEnum.INTEGER, JudgeValueTypeEnum.LONG, JudgeValueTypeEnum.DOUBLE, JudgeValueTypeEnum.BOOLEAN,
            JudgeValueTypeEnum.STRING, JudgeValueTypeEnum.INTEGER_ARRAY, JudgeValueTypeEnum.INTEGER_MATRIX,
            JudgeValueTypeEnum.STRING_ARRAY);

    private static JudgeCaseConfig config(String outputType, String... inputTypes) {
        JudgeCaseConfig config = new JudgeCaseConfig();
        config.setInputDefinitions(Arrays.stream(inputTypes).map(type -> parameter("value", type)).toList());
        JudgeValueDefinition output = new JudgeValueDefinition();
        output.setType(outputType);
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
    void replacesUntouchedTemplatesForEveryType() throws Exception {
        String[] types = TYPES_AT_THE_TIME.stream().map(Enum::name).toArray(String[]::new);
        for (JudgeValueTypeEnum output : TYPES_AT_THE_TIME) {
            JudgeCaseConfig config = config(output.name(), types);
            String json = new ObjectMapper().writeValueAsString(config);
            String legacy = LegacyJsonCppStarterCode.getDefaultStarterCode(config);

            Optional<String> replacement = V8__cpp_starter_oj_io.replacement(legacy, json);

            assertEquals(Optional.of(QuestionStarterCodeDefaults.getDefaultStarterCode(
                    QuestionSubmitLanguageEnum.CPLUSPLUS, config)), replacement, output.name());
            assertTrue(replacement.get().contains("oj::write(answer);"));
            assertFalse(replacement.get().contains("nlohmann"));
            // 换行符不同（在 Windows 上编辑保存过）也算没改
            assertTrue(V8__cpp_starter_oj_io.replacement(legacy.replace("\n", "\r\n"), json).isPresent());
        }
    }

    @Test
    void frozenGeneratorMatchesWhatTheTemplateUsedToBe() {
        String legacy = LegacyJsonCppStarterCode.getDefaultStarterCode(config("INTEGER_ARRAY", "INTEGER_ARRAY", "INTEGER"));

        assertTrue(legacy.contains("#include <nlohmann/json.hpp>"));
        assertTrue(legacy.contains("std::vector<int> valueInput0 = json::parse(readLine()).get<std::vector<int>>();"));
        assertTrue(legacy.contains("int valueInput1 = std::stoi(readLine());"));
        assertTrue(legacy.contains("std::cout << json(answer).dump();"));
    }

    @Test
    void keepsEditedTemplatesAndAnythingItCannotRead() throws Exception {
        JudgeCaseConfig config = config("INTEGER", "INTEGER");
        String json = new ObjectMapper().writeValueAsString(config);
        String legacy = LegacyJsonCppStarterCode.getDefaultStarterCode(config);

        assertTrue(V8__cpp_starter_oj_io.replacement(legacy + "// 我的思路\n", json).isEmpty());
        assertTrue(V8__cpp_starter_oj_io.replacement(legacy, "{not json").isEmpty());
        assertTrue(V8__cpp_starter_oj_io.replacement(null, json).isEmpty());
        // 其他语言的模板不会和 C++ 的旧模板一样
        String java = QuestionStarterCodeDefaults.getDefaultStarterCode(QuestionSubmitLanguageEnum.JAVA, config);
        assertTrue(V8__cpp_starter_oj_io.replacement(java, json).isEmpty());
    }

    @Test
    void questionsWithoutJudgeCasesUseTheDefaultInput() {
        String legacy = LegacyJsonCppStarterCode.getDefaultStarterCode(null);

        assertEquals(Optional.of(QuestionStarterCodeDefaults.getDefaultStarterCode(QuestionSubmitLanguageEnum.CPLUSPLUS,
                        null)),
                V8__cpp_starter_oj_io.replacement(legacy, null));
    }
}
