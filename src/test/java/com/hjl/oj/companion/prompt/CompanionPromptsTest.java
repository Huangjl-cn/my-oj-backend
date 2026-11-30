package com.hjl.oj.companion.prompt;

import com.hjl.oj.ai.config.AiProperties;
import com.hjl.oj.companion.hint.HintState;
import com.hjl.oj.model.dto.companion.CodeQuote;
import com.hjl.oj.model.dto.companion.CodeSnapshot;
import com.hjl.oj.model.entity.Question;
import com.hjl.oj.model.enums.HintModeEnum;
import com.hjl.oj.model.enums.HintTrackEnum;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanionPromptsTest {

    private final AiProperties properties = properties();

    private final CompanionPrompts prompts = new CompanionPrompts(properties);

    @Test
    void systemMessageInsertsQuestionContentVerbatimEvenWithTemplateBraces() {
        Question question = new Question();
        question.setTitle("矩阵求和");
        question.setContent("输入 {{1,2},{3,4}}，输出 $10");
        question.setAnswer("vector<vector<int>> m = {{1,2},{3,4}};");
        question.setJudgeConfig("{\"timeLimit\":1000,\"memoryLimit\":65536}");

        String system = prompts.systemMessage(question);

        assertTrue(system.contains("「鸭鸭」"));
        assertTrue(system.contains("输入 {{1,2},{3,4}}，输出 $10"));
        assertTrue(system.contains("{{1,2},{3,4}};"));
        assertTrue(system.contains("时间限制：1000 ms；内存限制：65536 KB"));
        assertTrue(system.contains("「手把手」") && system.contains("第一步") && system.contains("反例"));
    }

    @Test
    void chatMessageCarriesStateCodeWithLineNumbersAndUserText() {
        CodeSnapshot snapshot = new CodeSnapshot();
        snapshot.setCode("int a = 1;\r\nint b = 2;");
        snapshot.setLanguage("java");
        snapshot.setSelectionStartLine(2);
        snapshot.setSelectionEndLine(2);
        HintState state = new HintState(HintTrackEnum.BUG, 2, HintModeEnum.GUIDED);

        String message = prompts.chatMessage(state, snapshot, "", null, "这行有问题吗？");

        assertTrue(message.startsWith("【场景】"));
        assertTrue(message.contains("「手把手」") && message.contains("反例") && message.contains("editCode")
                && message.contains("suggestLevel"));
        assertTrue(message.contains("1| int a = 1;\n2| int b = 2;"));
        assertTrue(message.contains("选中了第 2 到第 2 行"));
        assertTrue(message.endsWith("【用户说】\n这行有问题吗？"));
        assertTrue(!message.contains("rewriteCode"));
    }

    @Test
    void codeToolsFollowTheLevel() {
        HintState direct = new HintState(HintTrackEnum.IDEA, 0, HintModeEnum.DIRECT);
        HintState handsOff = new HintState(HintTrackEnum.IDEA, 0, HintModeEnum.GUIDED);

        assertTrue(prompts.chatMessage(direct, new CodeSnapshot(), "", null, "直接告诉我").contains("rewriteCode"));
        String message = prompts.chatMessage(handsOff, new CodeSnapshot(), "", null, "帮我改一下");
        assertTrue(message.contains("这一档不改代码") && !message.contains("editCode"));
    }

    @Test
    void hintMessageNamesTheLevel() {
        HintState state = new HintState(HintTrackEnum.IDEA, 1, HintModeEnum.GUIDED);

        String message = prompts.hintMessage(state, new CodeSnapshot(), "", "", 0);

        assertTrue(message.startsWith("【场景】用户点了「提示」，要一条「搭把手」以内的提示。这次只给第一步。"));
        assertTrue(prompts.hintMessage(state, new CodeSnapshot(), "", "", 1).contains("这次给第二步"));
        assertTrue(prompts.hintMessage(state, new CodeSnapshot(), "", "", 3).contains("两步都给过了"));
        // 不插手不分步
        String handsOff = prompts.hintMessage(new HintState(HintTrackEnum.IDEA, 0, HintModeEnum.GUIDED),
                new CodeSnapshot(), "", "", 2);
        assertTrue(handsOff.startsWith("【场景】用户点了「提示」，要一条「不插手」以内的提示。") && !handsOff.contains("第一步"));
    }

    @Test
    void quotedCodeComesRightBeforeUserText() {
        CodeSnapshot snapshot = new CodeSnapshot();
        snapshot.setCode("int a = 1;\nint b = a + 1;");
        CodeQuote quote = new CodeQuote();
        quote.setStartLine(2);
        quote.setEndLine(2);
        quote.setCode("a + 1\r\n");
        HintState state = new HintState(HintTrackEnum.IDEA, 1, HintModeEnum.GUIDED);

        String message = prompts.chatMessage(state, snapshot, "", quote, "这里会溢出吗？");

        assertTrue(message.endsWith("【用户引用的代码】第 2 到第 2 行，用户这句话问的就是这一段：\n```\na + 1\n```"
                + "\n\n【用户说】\n这里会溢出吗？"));
        assertEquals("", CompanionPrompts.renderQuote(null));
    }

    @Test
    void longCodeIsTruncated() {
        CodeSnapshot snapshot = new CodeSnapshot();
        snapshot.setCode("x".repeat(properties.getCompanion().getMaxCodeChars() + 10));

        assertTrue(prompts.renderCode(snapshot).contains("代码过长"));
    }

    private static AiProperties properties() {
        AiProperties properties = new AiProperties();
        properties.getCompanion().setPersonaName("鸭鸭");
        properties.getCompanion().setMaxCodeChars(100);
        return properties;
    }
}
