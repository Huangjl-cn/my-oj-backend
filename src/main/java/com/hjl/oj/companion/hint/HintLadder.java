package com.hjl.oj.companion.hint;

import com.hjl.oj.companion.edit.EditKind;
import com.hjl.oj.model.enums.HintModeEnum;
import com.hjl.oj.model.enums.HintTrackEnum;

import java.util.List;
import java.util.Optional;

/**
 * 提示档位：不插手、搭把手、手把手由用户调，看答案只能通过「看答案」进入。
 *
 * <p>一个档位管两件事：最多透露多少（文字，靠提示词约束），能对代码做什么（{@link EditPermission}，由 CodeEditPolicy 强制）。
 * 每档对没思路（IDEA）和有 bug（BUG）各有一条规则，搭把手和手把手的规则分前后两步，用户再要时才给后一步。
 * 方向由模型判断，只给模型看。
 */
public final class HintLadder {

    public static final int MIN_LEVEL = 0;

    /**
     * 用户能直接调到的最高档位；看答案只能通过「看答案」进入
     */
    public static final int MAX_HINT_LEVEL = 2;

    public static final int SOLUTION_LEVEL = 3;

    /**
     * 新题的默认档位：搭把手
     */
    public static final int DEFAULT_LEVEL = 1;

    private static final List<HintStep> STEPS = List.of(
            new HintStep(0, "不插手", "理清题意、解释报错，不碰解法", "不改",
                    "不给任何解题信息（思路、观察、算法、复杂度都不提）；可以复述题意、澄清输入输出，用提问引导",
                    "不指出 bug 的位置和类型；只解释报错、判题结果的字面意思，可以建议通用排查方法（打印中间值、手算小样例）"),
            new HintStep(1, "搭把手", "点出方向和关键，或问题在哪一块", "修语法、加批注、搭框架",
                    "先给思考方向或要注意的约束，再给关键观察；不说算法和数据结构的名字，不给步骤",
                    "先说问题属于哪一类（边界、溢出、越界、初始化、超时等），再指出大致在哪段代码；不精确到行，不说怎么改"),
            new HintStep(2, "手把手", "讲算法和步骤，或给反例、指出错的行", "还能写你点名的部分",
                    "先说算法、数据结构和复杂度，再给步骤或伪代码；用户点名要的那部分可以写成代码，不给整份代码",
                    "先给一个反例（让代码出错的输入和期望输出），再精确指出出错的行、原因和改法"),
            new HintStep(3, "看答案", "完整的参考代码和讲解", "不限",
                    "不限：可以给完整参考代码并讲解",
                    "不限：可以直接改好"));

    private HintLadder() {
    }

    public static List<HintStep> steps() {
        return STEPS;
    }

    public static HintStep step(int level) {
        return STEPS.get(clamp(level));
    }

    public static String title(int level) {
        return step(level).title();
    }

    /**
     * 有问必答模式下相当于一直处在看答案
     */
    public static int effectiveLevel(int sessionLevel, HintModeEnum hintMode) {
        return hintMode == HintModeEnum.DIRECT ? SOLUTION_LEVEL : clamp(sessionLevel);
    }

    public static EditPermission editPermission(int level) {
        return switch (clamp(level)) {
            case 0 -> EditPermission.NONE;
            case 1 -> EditPermission.SKELETON;
            case 2 -> EditPermission.IMPLEMENT;
            default -> EditPermission.UNRESTRICTED;
        };
    }

    /**
     * 能做这类修改的最低档位
     */
    public static int requiredLevel(EditKind kind) {
        for (int level = MIN_LEVEL; level <= SOLUTION_LEVEL; level++) {
            if (editPermission(level).allows(kind)) {
                return level;
            }
        }
        return SOLUTION_LEVEL;
    }

    /**
     * 模型传来的档位：档位名或数字
     */
    public static Optional<Integer> parse(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        String value = text.strip().replace("「", "").replace("」", "");
        for (HintStep step : STEPS) {
            if (step.title().equals(value) || String.valueOf(step.level()).equals(value)) {
                return Optional.of(step.level());
            }
        }
        return Optional.empty();
    }

    public static int clamp(int level) {
        return Math.max(MIN_LEVEL, Math.min(SOLUTION_LEVEL, level));
    }

    /**
     * 完整档位的文字说明，放进系统提示词（对每个用户、每道题都相同，利于缓存）
     */
    public static String describeForPrompt() {
        StringBuilder text = new StringBuilder("【提示档位】用户只看到档位名；方向由你判断。有两步的，先给前一步，用户再要才给后一步。\n");
        for (HintStep step : STEPS) {
            text.append("- 「").append(step.title()).append("」\n");
            for (HintTrackEnum track : HintTrackEnum.values()) {
                text.append("  - ").append(track.getText()).append("（").append(track.name()).append("）：")
                        .append(step.rule(track)).append("\n");
            }
            text.append("  - 改代码：").append(editPermission(step.level()).getDescription()).append("\n");
        }
        return text.toString();
    }
}
