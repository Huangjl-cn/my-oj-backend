package com.hjl.oj.utils;

import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import com.hjl.oj.model.enums.JudgeValueTypeEnum;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;

import java.util.ArrayList;
import java.util.List;

/**
 * 根据题目输入、输出定义生成各语言初始代码模板。
 *
 * <p>输入从标准输入读：一个参数一行，每个值是 JSON（就是用例表里存的输入原文）。各语言都用一个 readLine 读一行，
 * 数字直接转换，字符串、布尔值、数组按 JSON 解析；答案按 JSON 打印。
 *
 * <p>沙箱每种语言的镜像里有判题读写库（见沙箱仓库的 docs/sandbox-images.md）：
 * <ul>
 *     <li>链表、二叉树：和 LeetCode 一样的 ListNode / TreeNode，读写库负责和用例里的数组互相转换；
 *     模板开头用一行注释写出节点的字段，方便照着写。</li>
 *     <li>C++ 的所有类型都用它读写：{@code oj::read<类型>()} 读一行、{@code oj::write(答案)} 打印，
 *     JSON 的解析和生成在镜像里预先编译好（直接 include nlohmann/json 每次提交都要编译它，慢且吃内存）。</li>
 * </ul>
 */
public final class QuestionStarterCodeDefaults {

    private static final String INPUT_COMMENT = "Input: one value per line (JSON)";

    private QuestionStarterCodeDefaults() {
    }

    /**
     * 根据题目的结构化判题配置生成可直接运行的模板。
     */
    public static String getDefaultStarterCode(QuestionSubmitLanguageEnum language,
                                               JudgeCaseConfig config) {
        List<JudgeParameterDefinition> definitions = config == null
                ? List.of(defaultInputDefinition())
                : config.getInputDefinitions() == null ? List.of() : config.getInputDefinitions();
        JudgeValueTypeEnum outputType = getType(config == null || config.getOutputDefinition() == null
                ? "INTEGER" : config.getOutputDefinition().getType());
        return switch (language) {
            case JAVA -> javaTemplate(definitions, outputType);
            case CPLUSPLUS -> cppTemplate(definitions, outputType);
            case GOLANG -> goTemplate(definitions, outputType);
            case PYTHON -> pythonTemplate(definitions, outputType);
            case JAVASCRIPT -> javascriptTemplate(definitions, outputType);
        };
    }

    private static JudgeParameterDefinition defaultInputDefinition() {
        JudgeParameterDefinition definition = new JudgeParameterDefinition();
        definition.setName("input");
        definition.setType("INTEGER");
        return definition;
    }

    private static JudgeValueTypeEnum getType(String type) {
        JudgeValueTypeEnum valueType = JudgeValueTypeEnum.getEnumByValue(type);
        return valueType == null ? JudgeValueTypeEnum.INTEGER : valueType;
    }

    // region 链表、二叉树

    /**
     * 是不是链表、二叉树这类节点结构（由判题读写库和数组互相转换）
     */
    private static boolean isNode(JudgeValueTypeEnum type) {
        return type == JudgeValueTypeEnum.LINKED_LIST || type == JudgeValueTypeEnum.BINARY_TREE;
    }

    /**
     * 输入、输出里用到的节点结构，按 链表、二叉树 的顺序
     */
    private static List<JudgeValueTypeEnum> nodeTypes(List<JudgeParameterDefinition> definitions,
                                                      JudgeValueTypeEnum outputType) {
        List<JudgeValueTypeEnum> used = new ArrayList<>();
        for (JudgeValueTypeEnum type : List.of(JudgeValueTypeEnum.LINKED_LIST, JudgeValueTypeEnum.BINARY_TREE)) {
            boolean inInputs = definitions.stream().anyMatch(definition -> getType(definition.getType()) == type);
            if (inInputs || outputType == type) {
                used.add(type);
            }
        }
        return used;
    }

    /**
     * 有没有不是节点结构的值（要用语言自己的 JSON 读写）
     */
    private static boolean usesPlainJson(List<JudgeParameterDefinition> definitions, JudgeValueTypeEnum outputType) {
        return !isNode(outputType)
                || definitions.stream().anyMatch(definition -> !isNode(getType(definition.getType())));
    }

    private static String nodeName(JudgeValueTypeEnum type) {
        return type == JudgeValueTypeEnum.LINKED_LIST ? "ListNode" : "TreeNode";
    }

    private static String nodeNames(List<JudgeValueTypeEnum> nodeTypes) {
        return String.join(", ", nodeTypes.stream().map(QuestionStarterCodeDefaults::nodeName).toList());
    }

    // endregion

    // region Java

    private static String javaTemplate(List<JudgeParameterDefinition> definitions,
                                       JudgeValueTypeEnum outputType) {
        List<JudgeValueTypeEnum> nodeTypes = nodeTypes(definitions, outputType);
        StringBuilder code = new StringBuilder();
        code.append("import com.google.gson.Gson;\n");
        code.append("import java.io.*;\n");
        code.append("import java.util.*;\n");
        if (!nodeTypes.isEmpty()) {
            code.append("import oj.io.Json;\n");
            for (JudgeValueTypeEnum type : nodeTypes) {
                code.append("import oj.io.").append(nodeName(type)).append(";\n");
            }
            code.append("\n");
            for (JudgeValueTypeEnum type : nodeTypes) {
                code.append(type == JudgeValueTypeEnum.LINKED_LIST
                        ? "// ListNode: int val; ListNode next;\n"
                        : "// TreeNode: int val; TreeNode left, right;\n");
            }
        }
        code.append("\n");
        code.append("public class Main {\n");
        // 判题读写库的 Gson 和 new Gson() 输出一样，只是多认得 ListNode、TreeNode
        code.append("    private static final Gson JSON = ")
                .append(nodeTypes.isEmpty() ? "new Gson()" : "Json.gson()").append(";\n\n");
        if (definitions.isEmpty()) {
            code.append("    public static void main(String[] args) {\n");
        } else {
            code.append("    public static void main(String[] args) throws IOException {\n");
            code.append("        // ").append(INPUT_COMMENT).append("\n");
            code.append("        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));\n");
            for (int i = 0; i < definitions.size(); i++) {
                code.append("        ").append(javaInputLine(definitions.get(i), i)).append("\n");
            }
            code.append("\n");
        }
        code.append("        // Write your solution here.\n");
        code.append("        ").append(javaType(outputType)).append(" answer = ")
                .append(javaDefault(outputType)).append(";\n");
        if (isNode(outputType)) {
            // 带上类型：答案是 null 时也按链表、二叉树写成 []
            code.append("        System.out.print(JSON.toJson(answer, ").append(nodeName(outputType))
                    .append(".class));\n");
        } else {
            code.append("        System.out.print(JSON.toJson(answer));\n");
        }
        code.append("    }\n");
        code.append("}\n");
        return code.toString();
    }

    private static String javaInputLine(JudgeParameterDefinition definition, int index) {
        String variable = variableName(definition, index);
        return switch (getType(definition.getType())) {
            case INTEGER -> "int " + variable + " = Integer.parseInt(in.readLine().trim());";
            case LONG -> "long " + variable + " = Long.parseLong(in.readLine().trim());";
            case DOUBLE -> "double " + variable + " = Double.parseDouble(in.readLine().trim());";
            case BOOLEAN -> "boolean " + variable + " = Boolean.parseBoolean(in.readLine().trim());";
            case STRING -> "String " + variable + " = JSON.fromJson(in.readLine(), String.class);";
            case INTEGER_ARRAY -> "int[] " + variable + " = JSON.fromJson(in.readLine(), int[].class);";
            case INTEGER_MATRIX -> "int[][] " + variable + " = JSON.fromJson(in.readLine(), int[][].class);";
            case STRING_ARRAY -> "String[] " + variable + " = JSON.fromJson(in.readLine(), String[].class);";
            case LINKED_LIST -> "ListNode " + variable + " = JSON.fromJson(in.readLine(), ListNode.class);";
            case BINARY_TREE -> "TreeNode " + variable + " = JSON.fromJson(in.readLine(), TreeNode.class);";
        };
    }

    private static String javaType(JudgeValueTypeEnum type) {
        return switch (type) {
            case INTEGER -> "int";
            case LONG -> "long";
            case DOUBLE -> "double";
            case BOOLEAN -> "boolean";
            case STRING -> "String";
            case INTEGER_ARRAY -> "List<Integer>";
            case INTEGER_MATRIX -> "List<List<Integer>>";
            case STRING_ARRAY -> "List<String>";
            case LINKED_LIST -> "ListNode";
            case BINARY_TREE -> "TreeNode";
        };
    }

    private static String javaDefault(JudgeValueTypeEnum type) {
        return switch (type) {
            case INTEGER -> "0";
            case LONG -> "0L";
            case DOUBLE -> "0.0d";
            case BOOLEAN -> "false";
            case STRING -> "\"\"";
            case INTEGER_ARRAY, INTEGER_MATRIX, STRING_ARRAY -> "new ArrayList<>()";
            case LINKED_LIST, BINARY_TREE -> "null";
        };
    }

    // endregion

    // region C++

    private static String cppTemplate(List<JudgeParameterDefinition> definitions,
                                      JudgeValueTypeEnum outputType) {
        List<JudgeValueTypeEnum> nodeTypes = nodeTypes(definitions, outputType);
        StringBuilder code = new StringBuilder();
        // 编译命令已经强制带上了 bits/stdc++.h，标准库不用再 include
        code.append("#include <oj/io.hpp>\n");
        for (JudgeValueTypeEnum type : nodeTypes) {
            code.append(type == JudgeValueTypeEnum.LINKED_LIST ? "#include <oj/list.hpp>\n" : "#include <oj/tree.hpp>\n");
        }
        code.append("\n");
        code.append("using namespace std;\n\n");
        if (!nodeTypes.isEmpty()) {
            for (JudgeValueTypeEnum type : nodeTypes) {
                code.append(type == JudgeValueTypeEnum.LINKED_LIST
                        ? "// ListNode: int val; ListNode *next;\n"
                        : "// TreeNode: int val; TreeNode *left, *right;\n");
            }
            code.append("\n");
        }
        code.append("int main() {\n");
        if (!definitions.isEmpty()) {
            code.append("    // ").append(INPUT_COMMENT).append("\n");
            for (int i = 0; i < definitions.size(); i++) {
                code.append("    ").append(cppInputLine(definitions.get(i), i)).append("\n");
            }
            code.append("\n");
        }
        code.append("    // Write your solution here.\n");
        code.append("    ").append(cppType(outputType)).append(" answer = ")
                .append(cppDefault(outputType)).append(";\n");
        code.append("    oj::write(answer);\n");
        code.append("    return 0;\n");
        code.append("}\n");
        return code.toString();
    }

    private static String cppInputLine(JudgeParameterDefinition definition, int index) {
        String type = cppType(getType(definition.getType()));
        return type + " " + variableName(definition, index) + " = oj::read<" + type + ">();";
    }

    private static String cppType(JudgeValueTypeEnum type) {
        return switch (type) {
            case INTEGER -> "int";
            case LONG -> "long long";
            case DOUBLE -> "double";
            case BOOLEAN -> "bool";
            case STRING -> "string";
            case INTEGER_ARRAY -> "vector<int>";
            case INTEGER_MATRIX -> "vector<vector<int>>";
            case STRING_ARRAY -> "vector<string>";
            case LINKED_LIST -> "ListNode*";
            case BINARY_TREE -> "TreeNode*";
        };
    }

    private static String cppDefault(JudgeValueTypeEnum type) {
        return switch (type) {
            case INTEGER -> "0";
            case LONG -> "0LL";
            case DOUBLE -> "0.0";
            case BOOLEAN -> "false";
            case STRING -> "\"\"";
            case INTEGER_ARRAY, INTEGER_MATRIX, STRING_ARRAY -> "{}";
            case LINKED_LIST, BINARY_TREE -> "nullptr";
        };
    }

    // endregion

    // region Go

    private static String goTemplate(List<JudgeParameterDefinition> definitions,
                                     JudgeValueTypeEnum outputType) {
        List<JudgeValueTypeEnum> nodeTypes = nodeTypes(definitions, outputType);
        StringBuilder code = new StringBuilder();
        code.append("package main\n\n");
        code.append("import (\n");
        if (!definitions.isEmpty()) {
            code.append("    \"bufio\"\n");
        }
        // Go 不许引入了不用：全是链表、二叉树时用不到 encoding/json
        if (usesPlainJson(definitions, outputType)) {
            code.append("    \"encoding/json\"\n");
        }
        code.append("    \"fmt\"\n");
        if (!nodeTypes.isEmpty()) {
            code.append("    \"oj\"\n");
        }
        if (!definitions.isEmpty()) {
            code.append("    \"os\"\n");
        }
        code.append(")\n\n");
        for (JudgeValueTypeEnum type : nodeTypes) {
            if (type == JudgeValueTypeEnum.LINKED_LIST) {
                code.append("// ListNode: Val int; Next *ListNode\n");
                code.append("type ListNode = oj.ListNode\n\n");
            } else {
                code.append("// TreeNode: Val int; Left, Right *TreeNode\n");
                code.append("type TreeNode = oj.TreeNode\n\n");
            }
        }
        if (!definitions.isEmpty()) {
            code.append("// ").append(INPUT_COMMENT).append("\n");
            code.append("func readLine(in *bufio.Reader) []byte {\n");
            code.append("    line, _ := in.ReadBytes('\\n')\n");
            code.append("    return line\n");
            code.append("}\n\n");
        }
        code.append("func main() {\n");
        if (!definitions.isEmpty()) {
            code.append("    in := bufio.NewReader(os.Stdin)\n");
            for (int i = 0; i < definitions.size(); i++) {
                String variable = variableName(definitions.get(i), i);
                JudgeValueTypeEnum type = getType(definitions.get(i).getType());
                code.append("    var ").append(variable).append(" ").append(goType(type)).append("\n");
                code.append("    _ = ").append(goUnmarshal(type)).append("(readLine(in), &")
                        .append(variable).append(")\n");
            }
            code.append("\n");
        }
        code.append("    // Write your solution here.\n");
        code.append("    var answer ").append(goType(outputType)).append(" = ")
                .append(goDefault(outputType)).append("\n");
        code.append("    output, _ := ").append(goMarshal(outputType)).append("(answer)\n");
        code.append("    fmt.Print(string(output))\n");
        code.append("}\n");
        return code.toString();
    }

    private static String goUnmarshal(JudgeValueTypeEnum type) {
        return switch (type) {
            case LINKED_LIST -> "oj.UnmarshalList";
            case BINARY_TREE -> "oj.UnmarshalTree";
            default -> "json.Unmarshal";
        };
    }

    private static String goMarshal(JudgeValueTypeEnum type) {
        return switch (type) {
            case LINKED_LIST -> "oj.MarshalList";
            case BINARY_TREE -> "oj.MarshalTree";
            default -> "json.Marshal";
        };
    }

    private static String goType(JudgeValueTypeEnum type) {
        return switch (type) {
            case INTEGER -> "int";
            case LONG -> "int64";
            case DOUBLE -> "float64";
            case BOOLEAN -> "bool";
            case STRING -> "string";
            case INTEGER_ARRAY -> "[]int";
            case INTEGER_MATRIX -> "[][]int";
            case STRING_ARRAY -> "[]string";
            case LINKED_LIST -> "*ListNode";
            case BINARY_TREE -> "*TreeNode";
        };
    }

    private static String goDefault(JudgeValueTypeEnum type) {
        return switch (type) {
            case INTEGER, LONG -> "0";
            case DOUBLE -> "0.0";
            case BOOLEAN -> "false";
            case STRING -> "\"\"";
            case INTEGER_ARRAY, INTEGER_MATRIX, STRING_ARRAY -> goType(type) + "{}";
            case LINKED_LIST, BINARY_TREE -> "nil";
        };
    }

    // endregion

    // region Python

    private static String pythonTemplate(List<JudgeParameterDefinition> definitions,
                                         JudgeValueTypeEnum outputType) {
        List<JudgeValueTypeEnum> nodeTypes = nodeTypes(definitions, outputType);
        StringBuilder code = new StringBuilder();
        code.append("import json\n");
        if (!nodeTypes.isEmpty()) {
            code.append("from oj import ").append(nodeNames(nodeTypes)).append("\n\n");
            for (JudgeValueTypeEnum type : nodeTypes) {
                code.append(type == JudgeValueTypeEnum.LINKED_LIST
                        ? "# ListNode: val, next\n"
                        : "# TreeNode: val, left, right\n");
            }
        }
        code.append("\n");
        if (!definitions.isEmpty()) {
            code.append("# ").append(INPUT_COMMENT).append("\n");
            for (int i = 0; i < definitions.size(); i++) {
                code.append(pythonInputLine(definitions.get(i), i)).append("\n");
            }
            code.append("\n");
        }
        code.append("# Write your solution here.\n");
        code.append("answer = ").append(pythonDefault(outputType)).append("\n");
        String printed = isNode(outputType) ? nodeName(outputType) + ".to_list(answer)" : "answer";
        code.append("print(json.dumps(").append(printed).append(", separators=(\",\", \":\")), end=\"\")\n");
        return code.toString();
    }

    private static String pythonInputLine(JudgeParameterDefinition definition, int index) {
        String variable = variableName(definition, index);
        return switch (getType(definition.getType())) {
            case INTEGER, LONG -> variable + " = int(input())";
            case DOUBLE -> variable + " = float(input())";
            case BOOLEAN, STRING, INTEGER_ARRAY, INTEGER_MATRIX, STRING_ARRAY ->
                    variable + " = json.loads(input())";
            case LINKED_LIST -> variable + " = ListNode.from_list(json.loads(input()))";
            case BINARY_TREE -> variable + " = TreeNode.from_list(json.loads(input()))";
        };
    }

    private static String pythonDefault(JudgeValueTypeEnum type) {
        return switch (type) {
            case INTEGER, LONG -> "0";
            case DOUBLE -> "0.0";
            case BOOLEAN -> "False";
            case STRING -> "\"\"";
            case INTEGER_ARRAY, INTEGER_MATRIX, STRING_ARRAY -> "[]";
            case LINKED_LIST, BINARY_TREE -> "None";
        };
    }

    // endregion

    // region JavaScript

    private static String javascriptTemplate(List<JudgeParameterDefinition> definitions,
                                             JudgeValueTypeEnum outputType) {
        List<JudgeValueTypeEnum> nodeTypes = nodeTypes(definitions, outputType);
        StringBuilder code = new StringBuilder();
        if (!nodeTypes.isEmpty()) {
            code.append("const { ").append(nodeNames(nodeTypes)).append(" } = require(\"oj\");\n\n");
            for (JudgeValueTypeEnum type : nodeTypes) {
                code.append(type == JudgeValueTypeEnum.LINKED_LIST
                        ? "// ListNode: val, next\n"
                        : "// TreeNode: val, left, right\n");
            }
            code.append("\n");
        }
        code.append("function toJson(value) {\n");
        code.append("    return JSON.stringify(value, (_, item) =>\n");
        code.append("        typeof item === \"bigint\" ? item.toString() : item);\n");
        code.append("}\n\n");
        if (!definitions.isEmpty()) {
            code.append("// ").append(INPUT_COMMENT).append("\n");
            code.append("const lines = require(\"fs\").readFileSync(0, \"utf8\").split(\"\\n\");\n");
            code.append("let lineIndex = 0;\n");
            code.append("const readLine = () => lines[lineIndex++];\n\n");
            for (int i = 0; i < definitions.size(); i++) {
                code.append(javascriptInputLine(definitions.get(i), i)).append("\n");
            }
            code.append("\n");
        }
        code.append("// Write your solution here.\n");
        code.append("let answer = ").append(javascriptDefault(outputType)).append(";\n");
        String printed = isNode(outputType) ? nodeName(outputType) + ".toArray(answer)" : "answer";
        code.append("process.stdout.write(toJson(").append(printed).append("));\n");
        return code.toString();
    }

    private static String javascriptInputLine(JudgeParameterDefinition definition, int index) {
        String variable = variableName(definition, index);
        return switch (getType(definition.getType())) {
            case INTEGER, DOUBLE -> "const " + variable + " = Number(readLine());";
            case LONG -> "const " + variable + " = BigInt(readLine());";
            case BOOLEAN, STRING, INTEGER_ARRAY, INTEGER_MATRIX, STRING_ARRAY ->
                    "const " + variable + " = JSON.parse(readLine());";
            case LINKED_LIST -> "const " + variable + " = ListNode.fromArray(JSON.parse(readLine()));";
            case BINARY_TREE -> "const " + variable + " = TreeNode.fromArray(JSON.parse(readLine()));";
        };
    }

    private static String javascriptDefault(JudgeValueTypeEnum type) {
        return switch (type) {
            case INTEGER -> "0";
            case LONG -> "0n";
            case DOUBLE -> "0.0";
            case BOOLEAN -> "false";
            case STRING -> "\"\"";
            case INTEGER_ARRAY, INTEGER_MATRIX, STRING_ARRAY -> "[]";
            case LINKED_LIST, BINARY_TREE -> "null";
        };
    }

    // endregion

    private static String variableName(JudgeParameterDefinition definition, int index) {
        String name = definition == null || definition.getName() == null
                ? "input" : definition.getName().replaceAll("[^A-Za-z0-9_]", "_");
        if (name.isBlank()) {
            name = "input";
        }
        if (Character.isDigit(name.charAt(0))) {
            name = "_" + name;
        }
        return name + "Input" + index;
    }
}
