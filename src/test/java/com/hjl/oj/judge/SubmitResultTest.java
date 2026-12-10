package com.hjl.oj.judge;

import com.hjl.oj.companion.context.Verdict;
import com.hjl.oj.model.enums.QuestionSubmitStatusEnum;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SubmitResultTest {

    @Test
    void acceptedOnlyWhenTheMessageIsExactlyAccepted() {
        assertEquals(new SubmitResult(1, 12, 2048, Verdict.ACCEPTED),
                SubmitResult.of(QuestionSubmitStatusEnum.SUCCEED, "{\"message\":\"Accepted\",\"time\":12,\"memory\":2048}"));
        // 和以前的 SQL（JSON_EXTRACT(judgeInfo, '$.message') = 'Accepted'）一样，多一个字都不算
        assertEquals(0, SubmitResult.of(QuestionSubmitStatusEnum.SUCCEED, "{\"message\":\"Accepted \"}").accepted());
    }

    @Test
    void otherVerdictsComeFromTheFirstLine() {
        SubmitResult wrong = SubmitResult.of(QuestionSubmitStatusEnum.SUCCEED,
                "{\"message\":\"Wrong Answer\\n用例: 2\",\"time\":30,\"memory\":4096}");
        assertEquals(new SubmitResult(0, 30, 4096, Verdict.WRONG_ANSWER), wrong);
        assertEquals(Verdict.TIME_LIMIT_EXCEEDED,
                SubmitResult.of(QuestionSubmitStatusEnum.SUCCEED, "{\"message\":\"Time Limit Exceeded\"}").verdict());
        assertEquals(Verdict.COMPILE_ERROR,
                SubmitResult.of(QuestionSubmitStatusEnum.SUCCEED, "{\"message\":\"编译错误\"}").verdict());
    }

    @Test
    void failedJudgingIsASystemErrorWithoutTimeOrMemory() {
        SubmitResult failed = SubmitResult.of(QuestionSubmitStatusEnum.FAILED,
                "{\"message\":\"系统错误\\n判题服务暂时不可用\",\"time\":5,\"memory\":6}");
        assertEquals(new SubmitResult(0, null, null, Verdict.SYSTEM_ERROR), failed);
    }

    @Test
    void oldChineseAcceptedIsNotASolveButStillReadsAsAccepted() {
        // 和以前一样：统计里的结果分类认「成功」，通过数只认 Accepted
        SubmitResult old = SubmitResult.of(QuestionSubmitStatusEnum.SUCCEED, "{\"message\":\"成功\"}");
        assertEquals(0, old.accepted());
        assertEquals(Verdict.ACCEPTED, old.verdict());
    }

    @Test
    void emptyOrBrokenJudgeInfoIsAnUnknownResult() {
        SubmitResult empty = SubmitResult.of(QuestionSubmitStatusEnum.SUCCEED, "{}");
        assertEquals(0, empty.accepted());
        assertNull(empty.timeMs());
        assertEquals(Verdict.UNKNOWN, empty.verdict());
        assertEquals(Verdict.UNKNOWN, SubmitResult.of(QuestionSubmitStatusEnum.SUCCEED, "not json").verdict());
    }
}
