package com.hjl.oj.account;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.RedisFailures;
import org.springframework.dao.DataAccessException;

import java.util.function.Supplier;

/**
 * 调 Redis 出错（连不上、超时）时直接回「稍后再试」：不退回内存，否则发版、重启时额度又被放大
 */
final class RedisCalls {

    private RedisCalls() {
    }

    static <T> T call(Supplier<T> action) {
        try {
            return action.get();
        } catch (DataAccessException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, RedisFailures.MESSAGE, e);
        }
    }

    static void run(Runnable action) {
        call(() -> {
            action.run();
            return null;
        });
    }
}
