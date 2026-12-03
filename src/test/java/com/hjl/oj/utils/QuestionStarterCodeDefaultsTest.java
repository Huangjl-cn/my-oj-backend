package com.hjl.oj.utils;

import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import com.hjl.oj.model.dto.question.JudgeValueDefinition;
import com.hjl.oj.model.enums.JudgeValueTypeEnum;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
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
    void cppTemplateUsesTheSandboxIoLibrary() {
        String code = QuestionStarterCodeDefaults.getDefaultStarterCode(
                QuestionSubmitLanguageEnum.CPLUSPLUS, config);

        assertTrue(code.contains("#include <oj/io.hpp>"));
        // 不再每次提交都编译 nlohmann/json
        assertFalse(code.contains("nlohmann"));
        assertTrue(code.contains("using namespace std;"));
        assertFalse(code.contains("std::"));
        assertTrue(code.contains("vector<int> numsInput0 = oj::read<vector<int>>();"));
        assertTrue(code.contains("int targetInput1 = oj::read<int>();"));
        assertTrue(code.indexOf("numsInput0") < code.indexOf("targetInput1"));
        assertTrue(code.contains("int main() {"));
        assertFalse(code.contains("argv"));
        assertTrue(code.contains("vector<int> answer = {};"));
        assertTrue(code.contains("oj::write(answer);"));
    }

    @Test
    void cppReadsEveryTypeTheSameWay() {
        JudgeCaseConfig everyType = new JudgeCaseConfig();
        everyType.setInputDefinitions(Arrays.stream(JudgeValueTypeEnum.values())
                .map(type -> definition("value", type.name()))
                .toList());
        String code = QuestionStarterCodeDefaults.getDefaultStarterCode(
                QuestionSubmitLanguageEnum.CPLUSPLUS, everyType);

        assertTrue(code.contains("long long valueInput1 = oj::read<long long>();"));
        assertTrue(code.contains("string valueInput4 = oj::read<string>();"));
        assertTrue(code.contains("vector<vector<int>> valueInput6 = oj::read<vector<vector<int>>>();"));
        assertTrue(code.contains("ListNode* valueInput8 = oj::read<ListNode*>();"));
        assertTrue(code.contains("TreeNode* valueInput9 = oj::read<TreeNode*>();"));
        assertTrue(code.contains("#include <oj/list.hpp>\n#include <oj/tree.hpp>"));
    }

    @Test
    void listAndTreeTemplatesUseTheSandboxLibraryInEveryLanguage() {
        JudgeCaseConfig config = new JudgeCaseConfig();
        config.setInputDefinitions(List.of(definition("head", "LINKED_LIST"), definition("root", "BINARY_TREE")));
        JudgeValueDefinition output = new JudgeValueDefinition();
        output.setType("BINARY_TREE");
        config.setOutputDefinition(output);

        String cpp = QuestionStarterCodeDefaults.getDefaultStarterCode(QuestionSubmitLanguageEnum.CPLUSPLUS, config);
        assertTrue(cpp.contains("// TreeNode: int val; TreeNode *left, *right;"));
        assertTrue(cpp.contains("TreeNode* answer = nullptr;"));

        String java = QuestionStarterCodeDefaults.getDefaultStarterCode(QuestionSubmitLanguageEnum.JAVA, config);
        assertTrue(java.contains("import oj.io.Json;\nimport oj.io.ListNode;\nimport oj.io.TreeNode;"));
        assertTrue(java.contains("// ListNode: int val; ListNode next;"));
        assertTrue(java.contains("private static final Gson JSON = Json.gson();"));
        assertTrue(java.contains("ListNode headInput0 = JSON.fromJson(in.readLine(), ListNode.class);"));
        assertTrue(java.contains("TreeNode answer = null;"));
        // 带上类型，答案是 null 时也写成 []
        assertTrue(java.contains("System.out.print(JSON.toJson(answer, TreeNode.class));"));

        String python = QuestionStarterCodeDefaults.getDefaultStarterCode(QuestionSubmitLanguageEnum.PYTHON, config);
        assertTrue(python.contains("from oj import ListNode, TreeNode"));
        assertTrue(python.contains("# TreeNode: val, left, right"));
        assertTrue(python.contains("rootInput1 = TreeNode.from_list(json.loads(input()))"));
        assertTrue(python.contains("print(json.dumps(TreeNode.to_list(answer), separators=(\",\", \":\")), end=\"\")"));

        String javascript = QuestionStarterCodeDefaults.getDefaultStarterCode(
                QuestionSubmitLanguageEnum.JAVASCRIPT, config);
        assertTrue(javascript.contains("const { ListNode, TreeNode } = require(\"oj\");"));
        assertTrue(javascript.contains("const headInput0 = ListNode.fromArray(JSON.parse(readLine()));"));
        assertTrue(javascript.contains("process.stdout.write(toJson(TreeNode.toArray(answer)));"));

        String go = QuestionStarterCodeDefaults.getDefaultStarterCode(QuestionSubmitLanguageEnum.GOLANG, config);
        assertTrue(go.contains("    \"oj\"\n"));
        // 全是链表、二叉树时用不到 encoding/json，引入了不用 Go 编译不过
        assertFalse(go.contains("encoding/json"));
        assertTrue(go.contains("type ListNode = oj.ListNode"));
        assertTrue(go.contains("type TreeNode = oj.TreeNode"));
        assertTrue(go.contains("    var rootInput1 *TreeNode\n    _ = oj.UnmarshalTree(readLine(in), &rootInput1)"));
        assertTrue(go.contains("output, _ := oj.MarshalTree(answer)"));
    }

    @Test
    void goKeepsEncodingJsonWhenOtherValuesNeedIt() {
        JudgeCaseConfig config = new JudgeCaseConfig();
        config.setInputDefinitions(List.of(definition("root", "BINARY_TREE")));
        JudgeValueDefinition output = new JudgeValueDefinition();
        output.setType("INTEGER");
        config.setOutputDefinition(output);

        String go = QuestionStarterCodeDefaults.getDefaultStarterCode(QuestionSubmitLanguageEnum.GOLANG, config);

        assertTrue(go.contains("\"encoding/json\""));
        assertTrue(go.contains("output, _ := json.Marshal(answer)"));
    }

    @Test
    void templatesWithoutListsOrTreesStayAsTheyWere() {
        for (QuestionSubmitLanguageEnum language : QuestionSubmitLanguageEnum.values()) {
            String code = QuestionStarterCodeDefaults.getDefaultStarterCode(language, config);
            assertFalse(code.contains("ListNode") || code.contains("TreeNode") || code.contains("oj.io")
                    || code.contains("from oj") || code.contains("require(\"oj\")"), language.getValue());
        }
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
            assertFalse(code.contains("readLine") || code.contains("input()") || code.contains("bufio")
                            || code.contains("oj::read"),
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
