package db.migration;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.model.dto.question.JudgeCaseConfig;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import com.hjl.oj.utils.QuestionStarterCodeDefaults;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 判题改从标准输入读：数据库里没人改过的初始代码（和改之前自动生成的模板一字不差）换成新模板。
 * 改过的保持原样，在日志里列出「题目 id/语言」，由出题人自己改读输入的那几行。
 */
public class V5__starter_code_stdin extends BaseJavaMigration {

    private static final Logger log = LoggerFactory.getLogger(V5__starter_code_stdin.class);

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        Map<Long, String> judgeCases = new HashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("select id, judgeCase from question")) {
            while (rows.next()) {
                judgeCases.put(rows.getLong(1), rows.getString(2));
            }
        }

        Map<Long, String> updates = new HashMap<>();
        List<String> kept = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "select id, questionId, language, starterCode from question_starter_code")) {
            while (rows.next()) {
                long questionId = rows.getLong(2);
                String language = rows.getString(3);
                Optional<String> replacement = replacement(rows.getString(4), language, judgeCases.get(questionId));
                if (replacement.isPresent()) {
                    updates.put(rows.getLong(1), replacement.get());
                } else {
                    kept.add(questionId + "/" + language);
                }
            }
        }

        // updateTime = updateTime：迁移不算有人改了初始代码
        try (PreparedStatement update = connection.prepareStatement(
                "update question_starter_code set starterCode = ?, updateTime = updateTime where id = ?")) {
            for (Map.Entry<Long, String> entry : updates.entrySet()) {
                update.setString(1, entry.getValue());
                update.setLong(2, entry.getKey());
                update.addBatch();
            }
            update.executeBatch();
        }
        if (kept.isEmpty()) {
            log.info("V5 初始代码改用标准输入：更新 {} 条", updates.size());
        } else {
            log.warn("V5 初始代码改用标准输入：更新 {} 条；{} 条改过或读不出判题配置，保持原样（题目 id/语言）：{}",
                    updates.size(), kept.size(), kept);
        }
    }

    /**
     * 存的是改之前自动生成的模板（只差换行符和首尾空白也算）就返回新模板；有人改过、语言或判题配置认不出时返回空
     */
    static Optional<String> replacement(String stored, String languageValue, String judgeCaseJson) {
        QuestionSubmitLanguageEnum language = QuestionSubmitLanguageEnum.getEnumByValue(languageValue);
        if (stored == null || language == null) {
            return Optional.empty();
        }
        JudgeCaseConfig config;
        try {
            config = judgeCaseJson == null || judgeCaseJson.isBlank()
                    ? null : MAPPER.readValue(judgeCaseJson, JudgeCaseConfig.class);
        } catch (Exception e) {
            return Optional.empty();
        }
        String legacy = LegacyArgsStarterCode.getDefaultStarterCode(language, config);
        if (!normalize(stored).equals(normalize(legacy))) {
            return Optional.empty();
        }
        return Optional.of(QuestionStarterCodeDefaults.getDefaultStarterCode(language, config));
    }

    private static String normalize(String code) {
        return code.replace("\r\n", "\n").strip();
    }
}
