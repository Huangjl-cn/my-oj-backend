package com.hjl.oj.companion.hint;

import com.hjl.oj.model.enums.HintModeEnum;
import com.hjl.oj.model.enums.HintTrackEnum;

/**
 * 用户在某道题上的提示状态。
 *
 * @param track         陪练判断的方向（只给模型用）
 * @param unlockedLevel 用户设的档位（会话里保存的值）
 * @param mode          用户的提示模式
 */
public record HintState(HintTrackEnum track, int unlockedLevel, HintModeEnum mode) {

    /**
     * 实际生效的档位：有问必答模式下视为看答案
     */
    public int effectiveLevel() {
        return HintLadder.effectiveLevel(unlockedLevel, mode);
    }

    public EditPermission editPermission() {
        return HintLadder.editPermission(effectiveLevel());
    }

    public HintState withLevel(int level) {
        return new HintState(track, HintLadder.clamp(level), mode);
    }

    /**
     * 写进用户消息的「当前提示状态」
     */
    public String describe() {
        HintStep step = HintLadder.step(effectiveLevel());
        StringBuilder text = new StringBuilder("【当前提示状态】\n");
        if (mode == HintModeEnum.DIRECT) {
            text.append("- 用户开了「有问必答」，按「看答案」处理\n");
        } else {
            text.append("- 档位：「").append(step.title()).append("」\n");
        }
        text.append("- 方向：").append(track.getText()).append("（").append(track.name()).append("）\n");
        text.append("- 最多说到：").append(step.rule(track)).append("\n");
        text.append("- 改代码：").append(editPermission().getDescription()).append("\n");
        return text.toString();
    }
}
