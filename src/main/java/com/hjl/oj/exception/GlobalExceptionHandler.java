package com.hjl.oj.exception;

import com.hjl.oj.common.BaseResponse;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.common.ResultUtils;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * 全局异常处理器
 */
@Hidden
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    /**
     * 客户端错误（4xxxx：未登录、参数错误、无权限等）是预期内的分支，记 warn 且不打堆栈，避免刷满错误日志；
     * 服务端错误（5xxxx）仍记 error 并带堆栈，便于定位抛出位置。
     */
    @ExceptionHandler(BusinessException.class)
    public BaseResponse<?> businessExceptionHandler(BusinessException e, HttpServletRequest request) {
        if (RedisFailures.isRedisFailure(e)) {
            log.error("Redis 连不上 {} {}: {}", request.getMethod(), request.getRequestURI(), RedisFailures.brief(e));
        } else if (e.getCode() >= ErrorCode.SYSTEM_ERROR.getCode()) {
            log.error("BusinessException", e);
        } else {
            log.warn("BusinessException: code={}, message={}", e.getCode(), e.getMessage());
        }
        return ResultUtils.error(e.getCode(), e.getMessage());
    }

    /**
     * 上传的文件超过 spring.servlet.multipart.max-file-size（图片的系统上限）
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public BaseResponse<?> maxUploadSizeExceededHandler(MaxUploadSizeExceededException e) {
        log.warn("上传的文件太大：{}", e.getMessage());
        return ResultUtils.error(ErrorCode.PARAMS_ERROR, "文件过大");
    }

    /**
     * 参数类型不对（比如 id 传了空串、字母）、少了必填参数、请求体不是合法的 JSON：是请求的问题，按参数错误回，
     * 记一行 warn 不打堆栈
     */
    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class,
            HttpMessageNotReadableException.class})
    public BaseResponse<?> badRequestHandler(Exception e, HttpServletRequest request) {
        log.warn("请求参数不对 {} {}: {}", request.getMethod(), request.getRequestURI(), briefOf(e));
        return ResultUtils.error(ErrorCode.PARAMS_ERROR);
    }

    private static String briefOf(Exception e) {
        if (e instanceof MethodArgumentTypeMismatchException mismatch) {
            return "参数 " + mismatch.getName() + " 的类型不对";
        }
        if (e instanceof MissingServletRequestParameterException missing) {
            return "少了参数 " + missing.getParameterName();
        }
        return "请求体读不懂";
    }

    /**
     * Redis 连不上、超时（取会话时最常见）回「服务暂时不可用，稍后再试」，记一行 error 不打堆栈：
     * Redis 挂掉的那几秒里每个登录用户的请求都会来一次，堆栈都一样。在 Controller 外面抛的由 {@link RedisDownFilter} 接
     */
    @ExceptionHandler(RuntimeException.class)
    public BaseResponse<?> runtimeExceptionHandler(RuntimeException e, HttpServletRequest request) {
        if (RedisFailures.isRedisFailure(e)) {
            log.error("Redis 连不上 {} {}: {}", request.getMethod(), request.getRequestURI(), RedisFailures.brief(e));
            return ResultUtils.error(ErrorCode.SYSTEM_ERROR, RedisFailures.MESSAGE);
        }
        log.error("RuntimeException", e);
        return ResultUtils.error(ErrorCode.SYSTEM_ERROR, "系统错误");
    }
}
