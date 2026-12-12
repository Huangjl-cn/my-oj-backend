package com.hjl.oj.exception;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.common.ErrorCode;
import io.lettuce.core.RedisConnectionException;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.session.web.http.SessionRepositoryFilter;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisDownFilterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final RedisDownFilter filter = new RedisDownFilter(objectMapper);

    @Test
    void sitsOutsideTheSessionFilter() {
        assertThat(filter.getOrder()).isLessThan(SessionRepositoryFilter.DEFAULT_ORDER);
    }

    @Test
    void redisBeingDownOutsideTheControllersIsJsonNotAnErrorPage() throws Exception {
        MockHttpServletResponse response = run(new RedisConnectionFailureException("Unable to connect to Redis",
                new RedisConnectionException("Connection refused")));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).startsWith("application/json");
        JsonNode body = objectMapper.readTree(response.getContentAsString());
        assertThat(body.get("code").asInt()).isEqualTo(ErrorCode.SYSTEM_ERROR.getCode());
        assertThat(body.get("message").asText()).isEqualTo(RedisFailures.MESSAGE);
    }

    @Test
    void aRedisFailureWrappedByTheServletIsCaughtToo() throws Exception {
        MockHttpServletResponse response = run(new ServletException("Request processing failed",
                new RedisConnectionFailureException("Unable to connect to Redis")));

        assertThat(response.getContentAsString()).contains(RedisFailures.MESSAGE);
    }

    @Test
    void otherErrorsPassThrough() {
        assertThatThrownBy(() -> run(new IllegalStateException("坏了")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aResponseAlreadyStartedIsLeftAlone() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/realtime/stream");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain(new HttpServlet() {
            @Override
            protected void service(HttpServletRequest req, HttpServletResponse res) throws IOException {
                res.getWriter().write("event: ready");
                res.flushBuffer();
                throw new RedisConnectionFailureException("Unable to connect to Redis");
            }
        });

        filter.doFilter(request, response, chain);

        assertThat(response.getContentAsString()).isEqualTo("event: ready");
    }

    private MockHttpServletResponse run(Exception thrown) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/user/get/login");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain(new HttpServlet() {
            @Override
            protected void service(HttpServletRequest req, HttpServletResponse res) throws ServletException {
                if (thrown instanceof ServletException servletException) {
                    throw servletException;
                }
                throw (RuntimeException) thrown;
            }
        });
        filter.doFilter(request, response, chain);
        return response;
    }
}
