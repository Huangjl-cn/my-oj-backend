package com.hjl.oj.service;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.dto.question.JudgeParameterDefinition;
import com.hjl.oj.model.dto.question.JudgeValueDefinition;
import com.hjl.oj.model.enums.JudgeValueTypeEnum;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 题目参数定义的序列化和校验，以及用例文本（输入、预期输出）的类型检查。
 */
@Service
public class JudgeCaseDataService {

    @Resource
    private ObjectMapper objectMapper;

    /**
     * 校验参数定义后，序列化为题目表中的 JSON 文本。
     */
    public String validateAndSerialize(JudgeCaseConfig config) {
        validate(config);
        try {
            return objectMapper.writeValueAsString(config);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "判题用例格式错误");
        }
    }

    /**
     * 从题目表中的 JSON 文本读取参数定义。
     */
    public JudgeCaseConfig deserialize(String json) {
        if (StringUtils.isBlank(json)) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "判题用例不存在");
        }
        try {
            return objectMapper.readValue(json, JudgeCaseConfig.class);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "判题用例格式错误");
        }
    }

    /**
     * 校验输入参数定义和输出类型。
     */
    public void validate(JudgeCaseConfig config) {
        ThrowUtils.throwIf(config == null, ErrorCode.PARAMS_ERROR, "判题配置不能为空");

        List<JudgeParameterDefinition> inputDefinitions = config.getInputDefinitions();
        ThrowUtils.throwIf(inputDefinitions == null, ErrorCode.PARAMS_ERROR, "输入参数定义不能为空");
        Set<String> names = new HashSet<>();
        for (JudgeParameterDefinition definition : inputDefinitions) {
            ThrowUtils.throwIf(definition == null || StringUtils.isBlank(definition.getName()),
                    ErrorCode.PARAMS_ERROR, "输入参数名称不能为空");
            ThrowUtils.throwIf(!names.add(definition.getName()),
                    ErrorCode.PARAMS_ERROR, "输入参数名称不能重复");
            requireType(definition.getType(), "输入参数类型错误");
        }

        JudgeValueDefinition outputDefinition = config.getOutputDefinition();
        ThrowUtils.throwIf(outputDefinition == null, ErrorCode.PARAMS_ERROR, "输出定义不能为空");
        requireType(outputDefinition.getType(), "输出类型错误");
    }

    /**
     * 检查一个用例的输入：一行一个参数，行数和参数个数一样，每行是对应类型的值。
     *
     * @return 对就是 null，不对是原因，如「nums 第 3 个元素不是整数」
     */
    public String checkInputText(List<JudgeParameterDefinition> definitions, String input) {
        List<String> lines = splitLines(input);
        if (lines.size() != definitions.size()) {
            return "输入有 " + lines.size() + " 行，应为 " + definitions.size() + " 行（一行一个参数）";
        }
        for (int i = 0; i < definitions.size(); i++) {
            String error = checkValueText(definitions.get(i).getType(), lines.get(i));
            if (error != null) {
                return definitions.get(i).getName() + " " + error;
            }
        }
        return null;
    }

    /**
     * 检查一段文本是不是指定类型的一个 JSON 值。边读边检查，几 MB 的数组也不用建整棵树。
     *
     * @return 对就是 null，不对是原因，如「第 2 行长度和第 1 行不一样」
     */
    public String checkValueText(String type, String text) {
        JudgeValueTypeEnum valueType = JudgeValueTypeEnum.getEnumByValue(type);
        if (valueType == null) {
            return "类型不存在";
        }
        if (StringUtils.isBlank(text)) {
            return "是空的";
        }
        try (JsonParser parser = objectMapper.getFactory().createParser(text)) {
            JsonToken token = parser.nextToken();
            JudgeValueTypeEnum elementType = JudgeValueTypeEnum.getEnumByValue(valueType.getElementType());
            String error = valueType == JudgeValueTypeEnum.BINARY_TREE ? treeError(parser, token)
                    : switch (valueType.getDimensions()) {
                        case 0 -> scalarError(valueType, parser, token);
                        case 1 -> arrayError(elementType, parser, token);
                        default -> matrixError(elementType, parser, token);
                    };
            if (error != null) {
                return error;
            }
            return parser.nextToken() == null ? null : "后面多了内容";
        } catch (JsonProcessingException e) {
            JsonLocation location = e.getLocation();
            return location == null ? "不是合法的 JSON"
                    : "不是合法的 JSON（第 " + location.getLineNr() + " 行第 " + location.getColumnNr() + " 列）";
        } catch (IOException e) {
            return "不是合法的 JSON";
        }
    }

    /**
     * 读一个 JSON 值（预期输出最多 1MB，可以建树）
     */
    public JsonNode readValue(String text) {
        try {
            return objectMapper.readTree(text);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "判题用例格式错误");
        }
    }

    /**
     * 按行拆开；空文本是零行
     */
    public static List<String> splitLines(String text) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return lines;
        }
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                lines.add(text.substring(start, i));
                start = i + 1;
            }
        }
        lines.add(text.substring(start));
        return lines;
    }

    private static String scalarError(JudgeValueTypeEnum type, JsonParser parser, JsonToken token) throws IOException {
        if (token == null) {
            return "不完整";
        }
        return switch (type) {
            case INTEGER -> token != JsonToken.VALUE_NUMBER_INT ? "不是整数"
                    : parser.getNumberType() == JsonParser.NumberType.INT ? null : "超出 int 范围";
            case LONG -> token == JsonToken.VALUE_NUMBER_INT && parser.getNumberType() != JsonParser.NumberType.BIG_INTEGER
                    || token == JsonToken.VALUE_STRING && isLongText(parser.getText()) ? null : "不是长整数";
            case DOUBLE -> token == JsonToken.VALUE_NUMBER_INT || token == JsonToken.VALUE_NUMBER_FLOAT ? null : "不是数字";
            case BOOLEAN -> token == JsonToken.VALUE_TRUE || token == JsonToken.VALUE_FALSE ? null : "不是 true 或 false";
            case STRING -> token == JsonToken.VALUE_STRING ? null : "不是字符串（要带双引号）";
            default -> "类型不对";
        };
    }

    private static String arrayError(JudgeValueTypeEnum elementType, JsonParser parser, JsonToken token)
            throws IOException {
        if (token != JsonToken.START_ARRAY) {
            return "要写成数组";
        }
        int index = 0;
        for (JsonToken item = parser.nextToken(); item != JsonToken.END_ARRAY; item = parser.nextToken()) {
            index++;
            String error = scalarError(elementType, parser, item);
            if (error != null) {
                return "第 " + index + " 个元素" + error;
            }
        }
        return null;
    }

    /**
     * 二叉树的层序数组，规则见 isTree；边读边检查
     */
    private static String treeError(JsonParser parser, JsonToken token) throws IOException {
        if (token != JsonToken.START_ARRAY) {
            return "要写成数组，例如 [1,null,2,3]";
        }
        int index = 0;
        long slots = 1;
        for (JsonToken item = parser.nextToken(); item != JsonToken.END_ARRAY; item = parser.nextToken()) {
            index++;
            if (item == null) {
                return "不完整";
            }
            boolean empty = item == JsonToken.VALUE_NULL;
            if (!empty) {
                String error = scalarError(JudgeValueTypeEnum.INTEGER, parser, item);
                if (error != null) {
                    return "第 " + index + " 个元素" + error;
                }
                if (slots == 0) {
                    return "第 " + index + " 个元素没有父节点（前面的空位都用完了）";
                }
                slots += 2;
            } else if (index == 1) {
                return "根节点不能是 null（空树写 []）";
            }
            if (slots > 0) {
                slots--;
            }
        }
        return null;
    }

    private static String matrixError(JudgeValueTypeEnum elementType, JsonParser parser, JsonToken token)
            throws IOException {
        if (token != JsonToken.START_ARRAY) {
            return "要写成二维数组";
        }
        int row = 0;
        int firstRowLength = -1;
        for (JsonToken rowToken = parser.nextToken(); rowToken != JsonToken.END_ARRAY; rowToken = parser.nextToken()) {
            row++;
            if (rowToken != JsonToken.START_ARRAY) {
                return rowToken == null ? "不完整" : "第 " + row + " 行不是数组";
            }
            int column = 0;
            for (JsonToken item = parser.nextToken(); item != JsonToken.END_ARRAY; item = parser.nextToken()) {
                column++;
                String error = scalarError(elementType, parser, item);
                if (error != null) {
                    return "第 " + row + " 行第 " + column + " 个元素" + error;
                }
            }
            if (firstRowLength < 0) {
                firstRowLength = column;
            } else if (column != firstRowLength) {
                return "第 " + row + " 行长度和第 1 行不一样";
            }
        }
        return null;
    }

    private static boolean isLongText(String text) {
        try {
            Long.parseLong(text);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * 判断 JSON 值是否符合指定的判题类型。
     */
    public boolean matches(String type, JsonNode value) {
        JudgeValueTypeEnum valueType = JudgeValueTypeEnum.getEnumByValue(type);
        if (valueType == null || value == null || value.isNull()) {
            return false;
        }
        return switch (valueType) {
            case INTEGER -> value.isIntegralNumber() && value.canConvertToInt();
            case LONG -> (value.isIntegralNumber() || value.isTextual()) && isLong(value);
            case DOUBLE -> value.isNumber() && Double.isFinite(value.doubleValue());
            case BOOLEAN -> value.isBoolean();
            case STRING -> value.isTextual();
            case INTEGER_ARRAY -> isArrayOf(value, this::isInteger);
            case INTEGER_MATRIX -> isMatrixOf(value, this::isInteger);
            case STRING_ARRAY -> isArrayOf(value, JsonNode::isTextual);
            case LINKED_LIST -> isArrayOf(value, this::isInteger);
            case BINARY_TREE -> isTree(value);
        };
    }

    /**
     * 二叉树的层序数组：元素是整数或 null；从根开始数空位，每个非空节点再带来左右两个空位，
     * 空位用完了还有元素就说明有节点没有父节点（例如 [1,null,null,2]）。末尾多写的 null 不算错
     */
    private boolean isTree(JsonNode value) {
        if (!value.isArray()) {
            return false;
        }
        long slots = 1;
        for (JsonNode item : value) {
            boolean empty = item.isNull();
            if (!empty && !isInteger(item)) {
                return false;
            }
            if (!empty) {
                if (slots == 0) {
                    return false;
                }
                slots += 2;
            }
            if (slots > 0) {
                slots--;
            }
        }
        return value.isEmpty() || !value.get(0).isNull();
    }

    private void requireType(String type, String message) {
        ThrowUtils.throwIf(JudgeValueTypeEnum.getEnumByValue(type) == null,
                ErrorCode.PARAMS_ERROR, message);
    }

    private boolean isInteger(JsonNode value) {
        return value != null && value.isIntegralNumber() && value.canConvertToInt();
    }

    private boolean isLong(JsonNode value) {
        try {
            if (value.isIntegralNumber()) {
                return value.canConvertToLong();
            } else {
                Long.parseLong(value.textValue());
            }
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private boolean isArrayOf(JsonNode value, java.util.function.Predicate<JsonNode> predicate) {
        if (!value.isArray()) {
            return false;
        }
        for (JsonNode item : value) {
            if (!predicate.test(item)) {
                return false;
            }
        }
        return true;
    }

    private boolean isMatrixOf(JsonNode value, java.util.function.Predicate<JsonNode> predicate) {
        if (!value.isArray()) {
            return false;
        }
        Integer columnCount = null;
        for (JsonNode row : value) {
            if (!row.isArray()) {
                return false;
            }
            if (columnCount == null) {
                columnCount = row.size();
            } else if (columnCount != row.size()) {
                return false;
            }
            if (!isArrayOf(row, predicate)) {
                return false;
            }
        }
        return true;
    }
}
