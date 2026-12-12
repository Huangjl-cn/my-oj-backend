package com.hjl.oj.ai.call;

import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiSyncCallLimiterTest {

    @Test
    void handsOutUpToTheLimitWithoutWaiting() {
        AiSyncCallLimiter limiter = new AiSyncCallLimiter(2);

        AiSyncCallLimiter.Permit first = limiter.acquire();
        AiSyncCallLimiter.Permit second = limiter.tryAcquire().orElseThrow();

        assertTrue(limiter.tryAcquire().isEmpty());
        BusinessException error = assertThrows(BusinessException.class, limiter::acquire);
        assertEquals(ErrorCode.AI_OVERLOADED.getCode(), error.getCode());
        assertEquals(2, limiter.inUse());
        first.close();
        first.close();
        assertEquals(1, limiter.inUse());
        second.close();
        assertEquals(0, limiter.inUse());
    }

    @Test
    void needsAtLeastOne() {
        assertThrows(IllegalArgumentException.class, () -> new AiSyncCallLimiter(0));
    }
}
