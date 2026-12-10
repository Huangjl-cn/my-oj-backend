package com.hjl.oj.judge.codesandbox.impl;

import com.hjl.oj.judge.codesandbox.SandboxUnavailableException;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 只有 HTTP 200 的执行结果才算判题结果，其他都是沙箱这边的问题
 */
class RemoteCodeSandboxResponseTest {

    @Test
    void executionResultsAreReturned() {
        for (int status : new int[]{1, 2, 3}) {
            ExecuteCodeResponse response = RemoteCodeSandbox.parseResponse(200,
                    "{\"outputList\":[\"1\"],\"status\":" + status + ",\"judgeInfo\":{\"message\":null,\"time\":1,\"memory\":1}}");
            assertEquals(status, response.getStatus());
            assertEquals(List.of("1"), response.getOutputList());
        }
    }

    @Test
    void httpErrorsAreNotResults() {
        assertThrows(SandboxUnavailableException.class,
                () -> RemoteCodeSandbox.parseResponse(401, "{\"code\":401,\"message\":\"unauthorized: bad signature\"}"));
        assertThrows(SandboxUnavailableException.class,
                () -> RemoteCodeSandbox.parseResponse(503, "{\"code\":503,\"message\":\"busy\"}"));
        assertThrows(SandboxUnavailableException.class, () -> RemoteCodeSandbox.parseResponse(502, ""));
    }

    @Test
    void sandboxSystemErrorsAreNotResults() {
        // 例如等编译名额超时、Docker 出错：和用户的代码无关
        assertThrows(SandboxUnavailableException.class, () -> RemoteCodeSandbox.parseResponse(200,
                "{\"outputList\":[],\"status\":4,\"judgeInfo\":{\"message\":\"System Error\\nwait compile slot timeout\"}}"));
    }

    @Test
    void responsesThatAreNotResultsAreRejected() {
        assertThrows(SandboxUnavailableException.class, () -> RemoteCodeSandbox.parseResponse(200, ""));
        assertThrows(SandboxUnavailableException.class, () -> RemoteCodeSandbox.parseResponse(200, "<html>bad gateway</html>"));
        assertThrows(SandboxUnavailableException.class, () -> RemoteCodeSandbox.parseResponse(200, "{\"code\":0}"));
    }
}
