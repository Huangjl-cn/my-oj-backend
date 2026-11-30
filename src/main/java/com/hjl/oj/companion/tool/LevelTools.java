package com.hjl.oj.companion.tool;

import com.hjl.oj.companion.hint.LevelSuggestion;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

/**
 * 用户要的帮助超出当前档位时，让模型请用户调档：界面上出一个「调到这一档」的按钮，用户点了会调档并重新问。
 * 只在还没到「看答案」时提供。
 */
public class LevelTools {

    private final LevelSuggestion suggestion;

    public LevelTools(LevelSuggestion suggestion) {
        this.suggestion = suggestion;
    }

    @Tool("用户要的帮助超出当前档位时调用：界面上会出现「调到这一档」的按钮，用户点了会调档并重新问你；不调用就没有按钮")
    public String suggestLevel(@P("需要的档位：搭把手、手把手或看答案") String level,
                               @P("要做的事，几个字，会展示给用户，如「写这部分实现」") String reason) {
        return suggestion.suggest(level, reason);
    }
}
