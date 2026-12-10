package db.migration;

import com.hjl.oj.judge.SubmitResult;
import com.hjl.oj.model.enums.QuestionSubmitStatusEnum;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 冻结在迁移里的判定规则，和写迁移时判完写入用的 SubmitResult 一模一样：回填出来的和之后判完写的口径一致
 */
class V22BackfillSubmitResultsTest {

    private static final List<String> JUDGE_INFOS = List.of(
            "{\"message\":\"Accepted\",\"time\":12,\"memory\":2048}",
            "{\"message\":\"Accepted \",\"time\":1,\"memory\":1}",
            "{\"message\":\"Wrong Answer\\n用例: 2\\n输入:\\n[1]\",\"time\":30,\"memory\":4096}",
            "{\"message\":\"Time Limit Exceeded\\n用例: 1\",\"time\":2000,\"memory\":1000}",
            "{\"message\":\"Memory Limit Exceeded\",\"time\":5,\"memory\":300000}",
            "{\"message\":\"内存溢出\",\"time\":5,\"memory\":300000}",
            "{\"message\":\"超时\",\"time\":9000}",
            "{\"message\":\"Compile Error\\nmain.cpp:1: error\"}",
            "{\"message\":\"编译错误\"}",
            "{\"message\":\"Runtime Error\\n用例: 3\",\"time\":3,\"memory\":3}",
            "{\"message\":\"Output Limit Exceeded\"}",
            "{\"message\":\"Dangerous Operation\"}",
            "{\"message\":\"System Error\"}",
            "{\"message\":\"系统错误\\n判题服务暂时不可用，试了 3 次都没有结果，请稍后重新提交\"}",
            "{\"message\":\"成功\",\"time\":1,\"memory\":1}",
            "{\"message\":\"  \\n\"}",
            "{\"message\":\"Presentation Error\"}",
            "{}",
            "not json");

    @Test
    void frozenRulesMatchTheJudgeAtTheTime() {
        for (QuestionSubmitStatusEnum status : List.of(QuestionSubmitStatusEnum.SUCCEED, QuestionSubmitStatusEnum.FAILED)) {
            for (String judgeInfo : JUDGE_INFOS) {
                SubmitResult expected = SubmitResult.of(status, judgeInfo);
                V22__backfill_submit_results.Result actual =
                        V22__backfill_submit_results.resultOf(status.getValue(), judgeInfo);
                String what = status + " " + judgeInfo;
                assertEquals(expected.accepted(), actual.accepted(), what);
                assertEquals(expected.timeMs(), actual.timeMs(), what);
                assertEquals(expected.memoryKb(), actual.memoryKb(), what);
                assertEquals(expected.verdict().name(), actual.verdict(), what);
            }
        }
    }
}
