package com.hjl.oj.exception;

import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.common.ResultUtils;
import io.lettuce.core.RedisCommandTimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class GlobalExceptionHandlerTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new Probe()).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void anEmptyMissingOrNonNumericIdIsAParamsErrorNotASystemError() throws Exception {
        mvc.perform(get("/probe").param("id", ""))
                .andExpect(jsonPath("$.code").value(ErrorCode.PARAMS_ERROR.getCode()));
        mvc.perform(get("/probe").param("id", "abc"))
                .andExpect(jsonPath("$.code").value(ErrorCode.PARAMS_ERROR.getCode()));
        mvc.perform(get("/probe"))
                .andExpect(jsonPath("$.code").value(ErrorCode.PARAMS_ERROR.getCode()));
        mvc.perform(get("/probe").param("id", "7"))
                .andExpect(jsonPath("$.data").value(7));
    }

    @Test
    void aBodyThatIsNotJsonIsAParamsError() throws Exception {
        mvc.perform(post("/probe").contentType(MediaType.APPLICATION_JSON).content("{不是 JSON"))
                .andExpect(jsonPath("$.code").value(ErrorCode.PARAMS_ERROR.getCode()));
    }

    @Test
    void otherRuntimeErrorsAreStillSystemErrors() throws Exception {
        mvc.perform(get("/probe/boom"))
                .andExpect(jsonPath("$.code").value(ErrorCode.SYSTEM_ERROR.getCode()));
    }

    @Test
    void redisBeingDownSaysTryAgainLater() throws Exception {
        mvc.perform(get("/probe/redis"))
                .andExpect(jsonPath("$.code").value(ErrorCode.SYSTEM_ERROR.getCode()))
                .andExpect(jsonPath("$.message").value(RedisFailures.MESSAGE));
    }

    @RestController
    static class Probe {

        @GetMapping("/probe")
        BaseResponse<Long> get(@RequestParam("id") long id) {
            return ResultUtils.success(id);
        }

        @PostMapping("/probe")
        BaseResponse<Integer> post(@RequestBody Map<String, Object> body) {
            return ResultUtils.success(body.size());
        }

        @GetMapping("/probe/boom")
        BaseResponse<Void> boom() {
            throw new IllegalStateException("坏了");
        }

        @GetMapping("/probe/redis")
        BaseResponse<Void> redis() {
            throw new QueryTimeoutException("Redis command timed out",
                    new RedisCommandTimeoutException("Command timed out after 500 millisecond(s)"));
        }
    }
}
