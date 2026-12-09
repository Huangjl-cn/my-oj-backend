package com.hjl.oj.aop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogInterceptorTest {

    @Test
    void lineHasNoParametersOnlySizes() {
        assertEquals("POST /api/question/question_submit/do 12ms body=2048B ip=1.2.3.4",
                LogInterceptor.line("POST", "/api/question/question_submit/do", 12, 2048, "1.2.3.4", null));
        assertEquals("GET /api/question/get/vo 3ms failed=BusinessException ip=1.2.3.4",
                LogInterceptor.line("GET", "/api/question/get/vo", 3, -1, "1.2.3.4", "BusinessException"));
    }

    @Test
    void pollingEndpointsAreQuiet() {
        assertTrue(LogInterceptor.QUIET_PATHS.contains("/api/question/question_submit/queue/status"));
    }
}
