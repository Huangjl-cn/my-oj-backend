package com.hjl.oj.exception;

import io.lettuce.core.RedisException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;

/**
 * Redis 连不上、超时的异常：登录会话、账号的计数和验证码都在 Redis 里。Redis 挂掉的那几秒，这类异常从
 * Spring Session、Spring Data Redis 里冒出来，常常被包了几层（比如超时是 QueryTimeoutException 包着 Lettuce 的异常）。
 * 这时回「服务暂时不可用，稍后再试」，只记一行日志，不打堆栈
 */
public final class RedisFailures {

    public static final String MESSAGE = "服务暂时不可用，稍后再试";

    /**
     * 最多往里看几层 cause，防止 cause 绕成环
     */
    private static final int MAX_DEPTH = 16;

    private RedisFailures() {
    }

    public static boolean isRedisFailure(Throwable e) {
        Throwable current = e;
        for (int depth = 0; current != null && depth < MAX_DEPTH; depth++) {
            if (current instanceof RedisConnectionFailureException || current instanceof RedisSystemException
                    || current instanceof RedisException) {
                return true;
            }
            current = current.getCause() == current ? null : current.getCause();
        }
        return false;
    }

    /**
     * 最里面那层异常的类名和说明，记日志用
     */
    public static String brief(Throwable e) {
        Throwable root = e;
        for (int depth = 0; depth < MAX_DEPTH && root.getCause() != null && root.getCause() != root; depth++) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + ": " + root.getMessage();
    }
}
