package db.migration;

import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import com.hjl.oj.model.enums.JudgeValueTypeEnum;

import java.util.List;

/**
 * C++ 初始代码改用判题读写库（oj/io.hpp）之前、用 nlohmann/json 读写的生成逻辑，原样冻结在这里，只给 V8 迁移判断
 * 「数据库里存的是不是当时自动生成、没人改过的模板」。不要再改它，也不要在别处用。
 * 当时只有 8 种值类型，之后加的类型走 default（当时的模板里不可能有）。
 */
final class LegacyJsonCppStarterCode {

    private static final String INPUT_COMMENT = "Input: one value per line (JSON)";

    private LegacyJsonCppStarterCode() {
    }

    /**
     * 根据题目的结构化判题配置生成当时的 C++ 模板。
     */
    static String getDefaultStarterCode(JudgeCaseConfig config) {
        List<JudgeParameterDefinition> definitions = config == null
                ? List.of(defaultInputDefinition())
                : config.getInputDefinitions() == null ? List.of() : config.getInputDefinitions();
        JudgeValueTypeEnum outputType = getType(config == null || config.getOutputDefinition() == null
                ? "INTEGER" : config.getOutputDefinition().getType());
        return cppTemplate(definitions, outputType);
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
            default -> throw new IllegalArgumentException("当时没有这个类型：" + definition.getType());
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
            default -> throw new IllegalArgumentException("当时没有这个类型：" + type);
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
            default -> throw new IllegalArgumentException("当时没有这个类型：" + type);
        };
    }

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
