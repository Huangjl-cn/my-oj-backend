package com.hjl.oj.service.impl;

import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.model.entity.Question;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class QuestionServiceImplValidTest {

    private final QuestionServiceImpl questionService = new QuestionServiceImpl();

    @Test
    void acceptsContentAndAnswerUpToTwentyThousandCharacters() {
        Question question = question("题".repeat(QuestionServiceImpl.MAX_TEXT_LENGTH),
                "解".repeat(QuestionServiceImpl.MAX_TEXT_LENGTH));

        assertDoesNotThrow(() -> questionService.validQuestion(question, true));
    }

    @Test
    void rejectsContentLongerThanTheLimit() {
        Question question = question("题".repeat(QuestionServiceImpl.MAX_TEXT_LENGTH + 1), "解");

        BusinessException error = assertThrows(BusinessException.class,
                () -> questionService.validQuestion(question, true));
        assertEquals("题面最多 2 万字", error.getMessage());
    }

    @Test
    void rejectsAnswerLongerThanTheLimit() {
        Question question = question("题", "解".repeat(QuestionServiceImpl.MAX_TEXT_LENGTH + 1));

        BusinessException error = assertThrows(BusinessException.class,
                () -> questionService.validQuestion(question, false));
        assertEquals("题解最多 2 万字", error.getMessage());
    }

    private static Question question(String content, String answer) {
        Question question = new Question();
        question.setTitle("重排链表");
        question.setContent(content);
        question.setAnswer(answer);
        question.setTags("[\"medium\"]");
        question.setJudgeCase("{\"inputDefinitions\":[],\"outputDefinition\":{\"type\":\"INTEGER\"}}");
        return question;
    }
}
