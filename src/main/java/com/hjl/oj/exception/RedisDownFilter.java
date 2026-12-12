package com.hjl.oj.exception;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.common.ResultUtils;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.http.MediaType;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Redis 挂掉时，登录用户的请求也回 JSON（{@link RedisFailures#MESSAGE}），而不是 Tomcat 的 500 错误页。
 *
 * <p>排在 Spring Session 的过滤器外面：会话在 Redis 里，取会话、请求结束时存会话都可能抛异常，
 * 有些在 Controller 外面，{@link GlobalExceptionHandler} 接不到。和别的接口错误一样回 HTTP 200，
 * 页面照常显示 message。响应已经开始写了就没办法了，只记日志。
 */
@Component
@Slf4j
public class RedisDownFilter extends OncePerRequestFilter implements Ordered {

    private final ObjectMapper objectMapper;

    public RedisDownFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public int getOrder() {
        return SessionRepositoryFilter.DEFAULT_ORDER - 1;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } catch (RuntimeException | ServletException e) {
            if (!RedisFailures.isRedisFailure(e)) {
                throw e;
            }
            log.error("Redis 连不上 {} {}: {}", request.getMethod(), request.getRequestURI(), RedisFailures.brief(e));
            if (response.isCommitted()) {
                return;
            }
            response.reset();
            response.setStatus(HttpServletResponse.SC_OK);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            objectMapper.writeValue(response.getOutputStream(),
                    ResultUtils.error(ErrorCode.SYSTEM_ERROR, RedisFailures.MESSAGE));
        }
    }
}
