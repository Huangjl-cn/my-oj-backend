package com.hjl.oj.aop;

import com.hjl.oj.account.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Set;

/**
 * 请求日志 AOP：每个请求结束时一行，只记方法、路径、耗时、请求体大小和 IP。
 *
 * <p>不打印参数：参数里有代码、用例（一次最多 16MB）、聊天内容，以前全文打进日志，大请求时又慢又占磁盘。
 * 排查要看参数时临时把 com.hjl.oj 调到 DEBUG（沙箱的请求和响应在 CodeSandboxProxy 里按 DEBUG 记）。
 * 页面每秒轮询的接口（{@link #QUIET_PATHS}）只在慢或出错时记，否则 100 个人等判题时一秒就是 100 行。
 */
@Aspect
@Component
@Slf4j
public class LogInterceptor {

    /**
     * 超过这么久的请求记 warn
     */
    static final long SLOW_MILLIS = 2_000L;

    static final Set<String> QUIET_PATHS = Set.of(
            "/api/question/question_submit/queue/status",
            "/api/question/judge-case/standard-run/get");

    @Around("execution(* com.hjl.oj.controller.*.*(..))")
    public Object doInterceptor(ProceedingJoinPoint point) throws Throwable {
        long started = System.nanoTime();
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
            return point.proceed();
        }
        HttpServletRequest request = servletAttributes.getRequest();
        Throwable failure = null;
        try {
            return point.proceed();
        } catch (Throwable e) {
            failure = e;
            throw e;
        } finally {
            long costMillis = (System.nanoTime() - started) / 1_000_000L;
            String path = request.getRequestURI();
            boolean quiet = QUIET_PATHS.contains(path) && failure == null && costMillis < SLOW_MILLIS;
            if (!quiet) {
                // 业务错误在响应体的 code 里，这里只记抛出了什么异常（由全局异常处理转成响应）
                String line = line(request.getMethod(), path, costMillis, request.getContentLengthLong(),
                        ClientIp.of(request), failure == null ? null : failure.getClass().getSimpleName());
                if (costMillis >= SLOW_MILLIS) {
                    log.warn("慢请求 {}", line);
                } else {
                    log.info(line);
                }
            }
        }
    }

    static String line(String method, String path, long costMillis, long bodyBytes, String ip, String failure) {
        StringBuilder text = new StringBuilder()
                .append(method).append(' ').append(path)
                .append(' ').append(costMillis).append("ms");
        if (bodyBytes > 0) {
            text.append(" body=").append(bodyBytes).append('B');
        }
        if (failure != null) {
            text.append(" failed=").append(failure);
        }
        return text.append(" ip=").append(ip).toString();
    }
}
