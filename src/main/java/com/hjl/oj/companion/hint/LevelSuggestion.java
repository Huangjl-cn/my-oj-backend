package com.hjl.oj.companion.hint;

import com.hjl.oj.model.vo.LevelSuggestionVO;
import org.apache.commons.lang3.StringUtils;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 一次请求里「要调到哪一档」的建议：模型调用 suggestLevel，或者改代码被档位拦下，或者提示说到了这一档的头，
 * 都记一笔，只留要求最高的那条；回答结束时交给前端出按钮。
 */
public class LevelSuggestion {

    static final int MAX_REASON_CHARS = 30;

    private static final Pattern NAMED_LEVEL = Pattern.compile("调到\\s*「(搭把手|手把手|看答案)」");

    private static final Pattern RAISE_LEVEL = Pattern.compile("调(一下|高)?档|档位调(一下|高)?|放开一档|升一档");

    private final int currentLevel;

    private Integer level;

    private String reason;

    /**
     * @param currentLevel 当前生效的档位
     */
    public LevelSuggestion(int currentLevel) {
        this.currentLevel = currentLevel;
    }

    /**
     * 模型调用 suggestLevel
     *
     * @return 给模型的结果说明
     */
    public synchronized String suggest(String levelText, String reason) {
        Optional<Integer> parsed = HintLadder.parse(levelText);
        if (parsed.isEmpty()) {
            return "档位只能是「搭把手」「手把手」或「看答案」";
        }
        int target = parsed.get();
        if (target <= currentLevel) {
            return "当前已经是「" + HintLadder.title(currentLevel) + "」，按这一档的规则做就行，不用调";
        }
        offer(target, reason);
        return "已经在你的回答下面放了「调到" + HintLadder.title(target) + "」的按钮，用一句话告诉他就行，不要越级回答";
    }

    /**
     * 记一笔建议：比当前档位高、比已有的建议高才留下
     */
    public synchronized void offer(int target, String reason) {
        int clamped = HintLadder.clamp(target);
        if (clamped <= currentLevel || (level != null && clamped <= level)) {
            return;
        }
        level = clamped;
        this.reason = StringUtils.abbreviate(StringUtils.trimToEmpty(reason), MAX_REASON_CHARS);
    }

    /**
     * 兜底：回答里说了要调档、但模型没调用 suggestLevel 时，照它说的放按钮。
     * 点名了档位（「调到「手把手」」）就用那一档，只说了要调档就建议高一档；已经有建议时不动。
     */
    public synchronized void offerFromText(String text) {
        if (level != null || text == null) {
            return;
        }
        Matcher named = NAMED_LEVEL.matcher(text);
        while (named.find()) {
            HintLadder.parse(named.group(1)).ifPresent(target -> offer(target, ""));
        }
        if (level == null && RAISE_LEVEL.matcher(text).find()) {
            offer(currentLevel + 1, "");
        }
    }

    public synchronized Optional<LevelSuggestionVO> toVO() {
        if (level == null) {
            return Optional.empty();
        }
        return Optional.of(new LevelSuggestionVO(level, HintLadder.title(level), reason));
    }
}
