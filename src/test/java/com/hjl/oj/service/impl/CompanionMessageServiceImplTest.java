package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.companion.memory.UserQuestions;
import com.hjl.oj.model.entity.CompanionMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

class CompanionMessageServiceImplTest {

    private CompanionMessageServiceImpl service;

    @BeforeEach
    void setUp() {
        service = spy(new CompanionMessageServiceImpl(new ObjectMapper()));
        doReturn(List.of(message(10L, "一"), message(40L, "二"), message(60L, "三"), message(70L, "四")))
                .when(service).list(any(Wrapper.class));
    }

    @Test
    void questionsAreSplitAtTheLastCompaction() {
        doReturn(message(50L, "整理笔记")).when(service).getOne(any(Wrapper.class));

        UserQuestions questions = service.userQuestions(3L);

        assertEquals(List.of("一", "二"), questions.earlier());
        assertEquals(List.of("三", "四"), questions.sinceLastCompaction());
    }

    @Test
    void beforeTheFirstCompactionEveryQuestionIsNew() {
        doReturn(null).when(service).getOne(any(Wrapper.class));

        UserQuestions questions = service.userQuestions(3L);

        assertEquals(List.of(), questions.earlier());
        assertEquals(List.of("一", "二", "三", "四"), questions.sinceLastCompaction());
    }

    private static CompanionMessage message(long id, String content) {
        CompanionMessage message = new CompanionMessage();
        message.setId(id);
        message.setContent(content);
        return message;
    }
}
