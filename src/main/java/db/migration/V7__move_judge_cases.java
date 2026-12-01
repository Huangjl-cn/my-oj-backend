package db.migration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 把题目表 judgeCase JSON 里的用例搬到 question_judge_case（V6 建的表），judgeCase 里只留参数定义和输出类型。
 * 输入按原来判题时的写法编码：一个参数一行，每个值写成 JSON（字符串带引号），和程序读到的标准输入一样。
 */
public class V7__move_judge_cases extends BaseJavaMigration {

    private static final Logger log = LoggerFactory.getLogger(V7__move_judge_cases.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        List<Long> ids = new ArrayList<>();
        List<String> jsons = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("select id, judgeCase from question")) {
            while (rows.next()) {
                ids.add(rows.getLong(1));
                jsons.add(rows.getString(2));
            }
        }

        int movedCases = 0;
        try (PreparedStatement insert = connection.prepareStatement(
                "insert into question_judge_case (questionId, sortOrder, input, expectedOutput) values (?, ?, ?, ?)");
             PreparedStatement update = connection.prepareStatement(
                     "update question set judgeCase = ?, updateTime = updateTime where id = ?")) {
            for (int i = 0; i < ids.size(); i++) {
                Converted converted = convert(jsons.get(i));
                if (converted == null) {
                    continue;
                }
                long questionId = ids.get(i);
                for (int order = 0; order < converted.cases().size(); order++) {
                    insert.setLong(1, questionId);
                    insert.setInt(2, order);
                    insert.setString(3, converted.cases().get(order)[0]);
                    insert.setString(4, converted.cases().get(order)[1]);
                    insert.addBatch();
                    movedCases++;
                }
                update.setString(1, converted.definitions());
                update.setLong(2, questionId);
                update.addBatch();
            }
            insert.executeBatch();
            update.executeBatch();
        }
        log.info("V7 用例搬到 question_judge_case：{} 道题，{} 个用例", ids.size(), movedCases);
    }

    /**
     * 一道题的 judgeCase JSON 拆成参数定义（去掉 cases 的 JSON）和用例（[输入, 预期输出]）。没有内容或读不出来返回 null
     */
    static Converted convert(String judgeCaseJson) throws Exception {
        if (judgeCaseJson == null || judgeCaseJson.isBlank()) {
            return null;
        }
        JsonNode root = MAPPER.readTree(judgeCaseJson);
        if (!(root instanceof ObjectNode object)) {
            return null;
        }
        JsonNode definitions = object.path("inputDefinitions");
        List<String[]> cases = new ArrayList<>();
        for (JsonNode judgeCase : object.path("cases")) {
            JsonNode inputs = judgeCase.path("inputs");
            List<String> lines = new ArrayList<>();
            for (int i = 0; i < definitions.size(); i++) {
                lines.add(encodeValue(definitions.get(i).path("type").asText(), inputs.get(i)));
            }
            cases.add(new String[]{String.join("\n", lines), judgeCase.path("expectedOutput").toString()});
        }
        object.remove("cases");
        return new Converted(MAPPER.writeValueAsString(object), cases);
    }

    /**
     * 原来判题时把一个值编码成一行的写法（JudgeInputEncoder，已删除）
     */
    private static String encodeValue(String type, JsonNode value) {
        if (value == null || value.isNull()) {
            return "null";
        }
        return switch (type) {
            case "STRING" -> TextNode.valueOf(value.asText()).toString();
            case "INTEGER_ARRAY", "INTEGER_MATRIX", "STRING_ARRAY" -> value.toString();
            default -> value.asText();
        };
    }

    /**
     * @param definitions 去掉 cases 后的 judgeCase JSON
     * @param cases       每个用例的 [输入, 预期输出]
     */
    record Converted(String definitions, List<String[]> cases) {
    }
}
