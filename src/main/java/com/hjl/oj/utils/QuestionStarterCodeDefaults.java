package com.hjl.oj.utils;

import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import com.hjl.oj.model.enums.JudgeValueTypeEnum;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;

import java.util.List;

/**
 * 根据题目输入、输出定义生成各语言初始代码模板。
 *
 * <p>输入从标准输入读：一个参数一行，每个值是 JSON（见 JudgeInputEncoder）。各语言都用一个 readLine 读一行，
 * 数字直接转换，字符串、布尔值、数组按 JSON 解析；答案按 JSON 打印。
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

    // region Java

    private static String javaTemplate(List<JudgeParameterDefinition> definitions,
                                       JudgeValueTypeEnum outputType) {
        StringBuilder code = new StringBuilder();
        code.append("import com.google.gson.Gson;\n");
        code.append("import java.io.*;\n");
        code.append("import java.util.*;\n\n");
        code.append("public class Main {\n");
        code.append("    private static final Gson JSON = new Gson();\n\n");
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
        code.append("        System.out.print(JSON.toJson(answer));\n");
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
        };
    }

    // endregion

    // region C++

    private static String cppTemplate(List<JudgeParameterDefinition> definitions,
                                      JudgeValueTypeEnum outputType) {
        StringBuilder code = new StringBuilder();
        code.append("#include <iostream>\n");
        code.append("#include <string>\n");
        code.append("#include <vector>\n");
        code.append("#include <nlohmann/json.hpp>\n\n");
        code.append("using json = nlohmann::json;\n\n");
        if (!definitions.isEmpty()) {
            code.append("// ").append(INPUT_COMMENT).append("\n");
            code.append("std::string readLine() {\n");
            code.append("    std::string line;\n");
            code.append("    std::getline(std::cin, line);\n");
            code.append("    return line;\n");
            code.append("}\n\n");
        }
        code.append("int main() {\n");
        for (int i = 0; i < definitions.size(); i++) {
            code.append("    ").append(cppInputLine(definitions.get(i), i)).append("\n");
        }
        if (!definitions.isEmpty()) {
            code.append("\n");
        }
        code.append("    // Write your solution here.\n");
        code.append("    ").append(cppType(outputType)).append(" answer = ")
                .append(cppDefault(outputType)).append(";\n");
        code.append("    std::cout << json(answer).dump();\n");
        code.append("    return 0;\n");
        code.append("}\n");
        return code.toString();
    }

    private static String cppInputLine(JudgeParameterDefinition definition, int index) {
        String variable = variableName(definition, index);
        return switch (getType(definition.getType())) {
            case INTEGER -> "int " + variable + " = std::stoi(readLine());";
            case LONG -> "long long " + variable + " = std::stoll(readLine());";
            case DOUBLE -> "double " + variable + " = std::stod(readLine());";
            case BOOLEAN -> "bool " + variable + " = json::parse(readLine()).get<bool>();";
            case STRING -> "std::string " + variable + " = json::parse(readLine()).get<std::string>();";
            case INTEGER_ARRAY -> "std::vector<int> " + variable
                    + " = json::parse(readLine()).get<std::vector<int>>();";
            case INTEGER_MATRIX -> "std::vector<std::vector<int>> " + variable
                    + " = json::parse(readLine()).get<std::vector<std::vector<int>>>();";
            case STRING_ARRAY -> "std::vector<std::string> " + variable
                    + " = json::parse(readLine()).get<std::vector<std::string>>();";
        };
    }

    private static String cppType(JudgeValueTypeEnum type) {
        return switch (type) {
            case INTEGER -> "int";
            case LONG -> "long long";
            case DOUBLE -> "double";
            case BOOLEAN -> "bool";
            case STRING -> "std::string";
            case INTEGER_ARRAY -> "std::vector<int>";
            case INTEGER_MATRIX -> "std::vector<std::vector<int>>";
            case STRING_ARRAY -> "std::vector<std::string>";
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
        };
    }

    // endregion

    // region Go

    private static String goTemplate(List<JudgeParameterDefinition> definitions,
                                     JudgeValueTypeEnum outputType) {
        StringBuilder code = new StringBuilder();
        code.append("package main\n\n");
        code.append("import (\n");
        if (!definitions.isEmpty()) {
            code.append("    \"bufio\"\n");
        }
        code.append("    \"encoding/json\"\n");
        code.append("    \"fmt\"\n");
        if (!definitions.isEmpty()) {
            code.append("    \"os\"\n");
        }
        code.append(")\n\n");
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
                code.append("    var ").append(variable).append(" ")
                        .append(goType(getType(definitions.get(i).getType()))).append("\n");
                code.append("    _ = json.Unmarshal(readLine(in), &").append(variable).append(")\n");
            }
            code.append("\n");
        }
        code.append("    // Write your solution here.\n");
        code.append("    var answer ").append(goType(outputType)).append(" = ")
                .append(goDefault(outputType)).append("\n");
        code.append("    output, _ := json.Marshal(answer)\n");
        code.append("    fmt.Print(string(output))\n");
        code.append("}\n");
        return code.toString();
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
        };
    }

    private static String goDefault(JudgeValueTypeEnum type) {
        return switch (type) {
            case INTEGER, LONG -> "0";
            case DOUBLE -> "0.0";
            case BOOLEAN -> "false";
            case STRING -> "\"\"";
            case INTEGER_ARRAY, INTEGER_MATRIX, STRING_ARRAY -> goType(type) + "{}";
        };
    }

    // endregion

    // region Python

    private static String pythonTemplate(List<JudgeParameterDefinition> definitions,
                                         JudgeValueTypeEnum outputType) {
        StringBuilder code = new StringBuilder();
        code.append("import json\n\n");
        if (!definitions.isEmpty()) {
            code.append("# ").append(INPUT_COMMENT).append("\n");
            for (int i = 0; i < definitions.size(); i++) {
                code.append(pythonInputLine(definitions.get(i), i)).append("\n");
            }
            code.append("\n");
        }
        code.append("# Write your solution here.\n");
        code.append("answer = ").append(pythonDefault(outputType)).append("\n");
        code.append("print(json.dumps(answer, separators=(\",\", \":\")), end=\"\")\n");
        return code.toString();
    }

    private static String pythonInputLine(JudgeParameterDefinition definition, int index) {
        String variable = variableName(definition, index);
        return switch (getType(definition.getType())) {
            case INTEGER, LONG -> variable + " = int(input())";
            case DOUBLE -> variable + " = float(input())";
            case BOOLEAN, STRING, INTEGER_ARRAY, INTEGER_MATRIX, STRING_ARRAY ->
                    variable + " = json.loads(input())";
        };
    }

    private static String pythonDefault(JudgeValueTypeEnum type) {
        return switch (type) {
            case INTEGER, LONG -> "0";
            case DOUBLE -> "0.0";
            case BOOLEAN -> "False";
            case STRING -> "\"\"";
            case INTEGER_ARRAY, INTEGER_MATRIX, STRING_ARRAY -> "[]";
        };
    }

    // endregion

    // region JavaScript

    private static String javascriptTemplate(List<JudgeParameterDefinition> definitions,
                                             JudgeValueTypeEnum outputType) {
        StringBuilder code = new StringBuilder();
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
        code.append("process.stdout.write(toJson(answer));\n");
        return code.toString();
    }

    private static String javascriptInputLine(JudgeParameterDefinition definition, int index) {
        String variable = variableName(definition, index);
        return switch (getType(definition.getType())) {
            case INTEGER, DOUBLE -> "const " + variable + " = Number(readLine());";
            case LONG -> "const " + variable + " = BigInt(readLine());";
            case BOOLEAN, STRING, INTEGER_ARRAY, INTEGER_MATRIX, STRING_ARRAY ->
                    "const " + variable + " = JSON.parse(readLine());";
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
