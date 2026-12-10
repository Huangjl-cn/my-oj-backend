package db.migration;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 回填 V21 加的结果列（accepted / timeMs / memoryKb / verdict）和每人每题的状态（user_question_status）。
 *
 * <p>提交按主键分批读（每批 500 条，只改判完的：已判完 2、判题失败 3），排队、判题中的留着，判完时由新代码写。
 * 判定规则冻结在这里，和写这个迁移时的 SubmitResult 一样（通过 = 已判完而且消息正好是 Accepted；
 * 结果分类按消息第一行的前缀，判题失败一律系统错误），之后改判定规则不影响这个迁移。
 *
 * <p>每人每题的状态：判完过的 (userId, questionId) 各一行；第一次通过 = 通过的提交里 id 最小的，
 * 第几次 = 这道题这个人的提交按 id 数到它（含排队、判题失败的），和判完时的写法一样
 */
public class V22__backfill_submit_results extends BaseJavaMigration {

    private static final Logger log = LoggerFactory.getLogger(V22__backfill_submit_results.class);

    private static final int BATCH = 500;

    private static final int SUCCEED = 2;

    private static final int FAILED = 3;

    /**
     * 消息第一行（转小写）的前缀 → 结果分类，按顺序认第一个对上的
     */
    private static final List<Map.Entry<String, List<String>>> PREFIXES = List.of(
            Map.entry("ACCEPTED", List.of("accepted", "成功", "通过")),
            Map.entry("WRONG_ANSWER", List.of("wrong answer", "答案错误")),
            Map.entry("TIME_LIMIT_EXCEEDED", List.of("time limit", "超时")),
            Map.entry("MEMORY_LIMIT_EXCEEDED", List.of("memory", "内存")),
            Map.entry("COMPILE_ERROR", List.of("compile", "编译错误")),
            Map.entry("RUNTIME_ERROR", List.of("runtime", "运行错误", "output limit", "输出溢出", "dangerous", "危险操作")),
            Map.entry("SYSTEM_ERROR", List.of("system", "系统错误")));

    record Result(int accepted, Integer timeMs, Integer memoryKb, String verdict) {
    }

    private record Row(long id, int status, String judgeInfo) {
    }

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        int filled = 0;
        long lastId = 0;
        try (PreparedStatement select = connection.prepareStatement(
                "select id, status, judgeInfo from question_submit where id > ? order by id limit " + BATCH);
             PreparedStatement update = connection.prepareStatement(
                     "update question_submit set accepted = ?, timeMs = ?, memoryKb = ?, verdict = ?,"
                             + " updateTime = updateTime where id = ?")) {
            while (true) {
                List<Row> rows = new ArrayList<>();
                select.setLong(1, lastId);
                try (ResultSet result = select.executeQuery()) {
                    while (result.next()) {
                        rows.add(new Row(result.getLong(1), result.getInt(2), result.getString(3)));
                    }
                }
                if (rows.isEmpty()) {
                    break;
                }
                for (Row row : rows) {
                    if (row.status() != SUCCEED && row.status() != FAILED) {
                        continue;
                    }
                    Result result = resultOf(row.status(), row.judgeInfo());
                    update.setInt(1, result.accepted());
                    setInt(update, 2, result.timeMs());
                    setInt(update, 3, result.memoryKb());
                    update.setString(4, result.verdict());
                    update.setLong(5, row.id());
                    update.addBatch();
                    filled++;
                }
                update.executeBatch();
                lastId = rows.getLast().id();
            }
        }
        int users;
        try (Statement statement = connection.createStatement()) {
            users = statement.executeUpdate("""
                    insert into user_question_status
                        (userId, questionId, accepted, firstAcceptedId, createTime)
                    select userId, questionId, max(accepted), min(case when accepted = 1 then id end), min(createTime)
                    from question_submit
                    where isDelete = 0 and accepted is not null
                    group by userId, questionId""");
            statement.executeUpdate("""
                    update user_question_status s
                        join (select id, createTime,
                                     row_number() over (partition by userId, questionId order by id) as attemptNo
                              from question_submit
                              where isDelete = 0) t on t.id = s.firstAcceptedId
                    set s.firstAcceptedTime = t.createTime, s.attemptsToAccept = t.attemptNo""");
        }
        log.info("回填了 {} 个判完的提交的结果列，{} 行每人每题的状态", filled, users);
    }

    static Result resultOf(int status, String judgeInfo) {
        JSONObject info = judgeInfo != null && JSONUtil.isTypeJSONObject(judgeInfo)
                ? JSONUtil.parseObj(judgeInfo) : new JSONObject();
        String message = info.getStr("message");
        boolean judged = status == SUCCEED;
        boolean accepted = judged && "Accepted".equals(message);
        return new Result(accepted ? 1 : 0, judged ? intOf(info.getLong("time")) : null,
                judged ? intOf(info.getLong("memory")) : null, verdictOf(status, message));
    }

    private static String verdictOf(int status, String message) {
        if (status == FAILED) {
            return "SYSTEM_ERROR";
        }
        String text = message == null ? "" : message.strip();
        int newline = text.indexOf('\n');
        String firstLine = (newline < 0 ? text : text.substring(0, newline)).strip().toLowerCase(Locale.ROOT);
        if (firstLine.isEmpty()) {
            return "UNKNOWN";
        }
        for (Map.Entry<String, List<String>> entry : PREFIXES) {
            if (entry.getValue().stream().anyMatch(firstLine::startsWith)) {
                return entry.getKey();
            }
        }
        return "UNKNOWN";
    }

    private static Integer intOf(Long value) {
        return value == null ? null : (int) Math.max(0, Math.min(Integer.MAX_VALUE, value));
    }

    private static void setInt(PreparedStatement statement, int index, Integer value) throws Exception {
        if (value == null) {
            statement.setNull(index, Types.INTEGER);
        } else {
            statement.setInt(index, value);
        }
    }
}
