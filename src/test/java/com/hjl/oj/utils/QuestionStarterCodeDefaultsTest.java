package com.hjl.oj.utils;

import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import com.hjl.oj.model.dto.question.JudgeValueDefinition;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestionStarterCodeDefaultsTest {

    private final JudgeCaseConfig config = config();

    @Test
    void javaTemplateUsesGsonForStructuredInputAndOutput() {
        String code = QuestionStarterCodeDefaults.getDefaultStarterCode(
                QuestionSubmitLanguageEnum.JAVA, config);

        assertTrue(code.contains("import com.google.gson.Gson;"));
        assertTrue(code.contains("public static void main(String[] args) throws IOException {"));
        assertTrue(code.contains("BufferedReader in = new BufferedReader(new InputStreamReader(System.in));"));
        assertTrue(code.contains("int[] numsInput0 = JSON.fromJson(in.readLine(), int[].class);"));
        assertTrue(code.contains("int targetInput1 = Integer.parseInt(in.readLine().trim());"));
        assertTrue(code.indexOf("numsInput0") < code.indexOf("targetInput1"));
        assertFalse(code.contains("args["));
        assertTrue(code.contains("List<Integer> answer = new ArrayList<>();"));
        assertTrue(code.contains("System.out.print(JSON.toJson(answer));"));
    }

    @Test
    void javaArrayOutputsUseGrowableCollections() {
        assertTrue(javaOutputCode("INTEGER_MATRIX")
                .contains("List<List<Integer>> answer = new ArrayList<>();"));
        assertTrue(javaOutputCode("STRING_ARRAY")
                .contains("List<String> answer = new ArrayList<>();"));
    }

    @Test
    void cppTemplateUsesNlohmannJsonForStructuredInputAndOutput() {
        String code = QuestionStarterCodeDefaults.getDefaultStarterCode(
                QuestionSubmitLanguageEnum.CPLUSPLUS, config);

        assertTrue(code.contains("#include <nlohmann/json.hpp>"));
        assertTrue(code.contains("std::getline(std::cin, line);"));
        assertTrue(code.contains("json::parse(readLine()).get<std::vector<int>>()"));
        assertTrue(code.contains("int targetInput1 = std::stoi(readLine());"));
        assertTrue(code.contains("int main() {"));
        assertFalse(code.contains("argv"));
        assertTrue(code.contains("std::vector<int> answer = {};"));
        assertTrue(code.contains("std::cout << json(answer).dump();"));
    }

    @Test
    void standardLibraryLanguagesParseAndSerializeJson() {
        String goCode = QuestionStarterCodeDefaults.getDefaultStarterCode(
                QuestionSubmitLanguageEnum.GOLANG, config);
        String pythonCode = QuestionStarterCodeDefaults.getDefaultStarterCode(
                QuestionSubmitLanguageEnum.PYTHON, config);
        String javascriptCode = QuestionStarterCodeDefaults.getDefaultStarterCode(
                QuestionSubmitLanguageEnum.JAVASCRIPT, config);

        assertTrue(goCode.contains("in := bufio.NewReader(os.Stdin)"));
        assertTrue(goCode.contains("_ = json.Unmarshal(readLine(in), &numsInput0)"));
        assertTrue(goCode.contains("var targetInput1 int"));
        assertFalse(goCode.contains("os.Args"));
        assertTrue(goCode.contains("var answer []int = []int{}"));
        assertTrue(goCode.contains("json.Marshal(answer)"));
        assertTrue(pythonCode.contains("numsInput0 = json.loads(input())"));
        assertTrue(pythonCode.contains("targetInput1 = int(input())"));
        assertFalse(pythonCode.contains("sys.argv"));
        assertTrue(pythonCode.contains("json.dumps(answer"));
        assertTrue(javascriptCode.contains("readFileSync(0, \"utf8\")"));
        assertTrue(javascriptCode.contains("const numsInput0 = JSON.parse(readLine());"));
        assertTrue(javascriptCode.contains("const targetInput1 = Number(readLine());"));
        assertFalse(javascriptCode.contains("process.argv"));
        assertTrue(javascriptCode.contains("process.stdout.write(toJson(answer));"));
    }

    @Test
    void templatesWithoutInputsReadNothing() {
        JudgeCaseConfig noInputs = configWithOutput("INTEGER");
        noInputs.setInputDefinitions(List.of());
        for (QuestionSubmitLanguageEnum language : QuestionSubmitLanguageEnum.values()) {
            String code = QuestionStarterCodeDefaults.getDefaultStarterCode(language, noInputs);
            assertFalse(code.contains("readLine") || code.contains("input()") || code.contains("bufio"),
                    language.getValue());
        }
    }

    private JudgeCaseConfig config() {
        return configWithOutput("INTEGER_ARRAY");
    }

    private String javaOutputCode(String outputType) {
        return QuestionStarterCodeDefaults.getDefaultStarterCode(
                QuestionSubmitLanguageEnum.JAVA, configWithOutput(outputType));
    }

    private JudgeCaseConfig configWithOutput(String outputType) {
        JudgeCaseConfig config = new JudgeCaseConfig();
        config.setInputDefinitions(List.of(
                definition("nums", "INTEGER_ARRAY"),
                definition("target", "INTEGER")));
        JudgeValueDefinition outputDefinition = new JudgeValueDefinition();
        outputDefinition.setType(outputType);
        config.setOutputDefinition(outputDefinition);
        return config;
    }

    private JudgeParameterDefinition definition(String name, String type) {
        JudgeParameterDefinition definition = new JudgeParameterDefinition();
        definition.setName(name);
        definition.setType(type);
        return definition;
    }
}
