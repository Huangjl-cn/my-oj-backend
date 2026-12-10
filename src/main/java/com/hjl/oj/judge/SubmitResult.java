package com.hjl.oj.judge;

import cn.hutool.json.JSONUtil;
import com.hjl.oj.companion.context.Verdict;
import com.hjl.oj.companion.context.VerdictClassifier;
import com.hjl.oj.judge.codesandbox.model.JudgeInfo;
import com.hjl.oj.model.enums.JudgeResultEnum;
import com.hjl.oj.model.enums.QuestionSubmitStatusEnum;

/**
 * 判完的提交存成真列的结果（question_submit 的 accepted / timeMs / memoryKb / verdict），由状态和判题信息算出，
 * 口径和以前读 judgeInfo 的 SQL、统计一样：通过 = 已判完而且消息正好是 Accepted（{@link JudgeResultEnum}）；
 * 结果分类按消息第一行（{@link VerdictClassifier}，判题失败一律系统错误）；用时、内存只有判完的才有
 *
 * @param accepted 1 通过 / 0 没通过
 */
public record SubmitResult(int accepted, Integer timeMs, Integer memoryKb, Verdict verdict) {

    /**
     * @param status 终态：SUCCEED 或 FAILED
     */
    public static SubmitResult of(QuestionSubmitStatusEnum status, String judgeInfoJson) {
        JudgeInfo info = parse(judgeInfoJson);
        String message = info.getMessage();
        boolean accepted = JudgeResultEnum.from(status.getValue(), message) == JudgeResultEnum.ACCEPTED;
        boolean judged = status == QuestionSubmitStatusEnum.SUCCEED;
        return new SubmitResult(accepted ? 1 : 0, judged ? toInt(info.getTime()) : null,
                judged ? toInt(info.getMemory()) : null, VerdictClassifier.classify(status.getValue(), message));
    }

    public boolean isAccepted() {
        return accepted == 1;
    }

    private static JudgeInfo parse(String json) {
        if (json == null || json.isBlank() || !JSONUtil.isTypeJSONObject(json)) {
            return new JudgeInfo();
        }
        return JSONUtil.toBean(json, JudgeInfo.class);
    }

    private static Integer toInt(Long value) {
        return value == null ? null : (int) Math.max(0, Math.min(Integer.MAX_VALUE, value));
    }
}
