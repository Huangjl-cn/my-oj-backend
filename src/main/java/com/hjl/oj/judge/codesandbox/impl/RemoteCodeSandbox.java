package com.hjl.oj.judge.codesandbox.impl;

import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONUtil;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.judge.codesandbox.CodeSandbox;
import com.hjl.oj.judge.codesandbox.auth.SandboxAuthSigner;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeRequest;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeResponse;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 远程代码沙箱（实际调用接口的沙箱）
 *
 * <p>调用鉴权采用 ECDSA 请求签名（见 {@link SandboxAuthSigner}）：
 * 每个请求携带 key-id / timestamp / nonce / 签名四个请求头，
 * 沙箱侧验签、校验时间窗并拒绝重复 nonce（协议细节见 docs/sandbox-auth/README.md）。
 */
@Component
public class RemoteCodeSandbox implements CodeSandbox {

    private static final String EXECUTE_CODE_PATH = "/executeCode";

    /**
     * 请求没带时间上限时沙箱用的每个用例 CPU 时间上限，和沙箱能设的最大值（沙箱 DockerExecutionEngine 的常量）
     */
    private static final long SANDBOX_DEFAULT_TIME_LIMIT_MILLIS = 8_000L;

    private static final long SANDBOX_MAX_TIME_LIMIT_MILLIS = 10_000L;

    @Value("${codesandbox.url}")
    private String codesandboxUrl;

    /**
     * 连接超时，也是读取超时里和用例数无关的部分，见 readTimeoutMillis
     */
    @Value("${codesandbox.timeout:70000}")
    private int timeout;

    /**
     * 判题中的提交超过这么久会被当作进程中断遗留、重新排队；读取超时不能比它长，否则同一个提交会被判两次
     */
    @Value("${judge.queue.stale-running-minutes:10}")
    private int staleRunningMinutes;

    @Resource
    private SandboxAuthSigner sandboxAuthSigner;

    @Override
    public ExecuteCodeResponse executeCode(ExecuteCodeRequest executeCodeRequest) {
        String url = codesandboxUrl + EXECUTE_CODE_PATH;
        String json = JSONUtil.toJsonStr(executeCodeRequest);
        Map<String, String> authHeaders = sandboxAuthSigner.buildAuthHeaders(json);

        // 使用 try-with-resources 确保 HTTP 连接资源被正确关闭
        try (HttpResponse response = HttpUtil.createPost(url)
                .addHeaders(authHeaders)
                .body(json)
                .setConnectionTimeout(timeout)
                .setReadTimeout(readTimeoutMillis(executeCodeRequest, timeout, staleRunningMinutes))
                .execute()) {

            String responseStr = response.body();
            if (StringUtils.isBlank(responseStr)) {
                throw new BusinessException(ErrorCode.API_REQUEST_ERROR,
                        "executeCode error, path=" + EXECUTE_CODE_PATH + ", message = " + responseStr);
            }
            return JSONUtil.toBean(responseStr, ExecuteCodeResponse.class);
        } catch (BusinessException e) {
            // 业务异常直接抛出
            throw e;
        } catch (Exception e) {
            // 其他异常包装为业务异常
            throw new BusinessException(ErrorCode.API_REQUEST_ERROR,
                    "executeCode error, path=" + EXECUTE_CODE_PATH + ": " + e.getMessage());
        }
    }

    /**
     * 等沙箱返回最多等多久：沙箱处理一次请求最长要「等编译名额 30 秒 + 编译超时 30 秒 + 用例数 × (墙钟上限 + 1 秒)」，
     * 墙钟上限是每个用例 CPU 时间上限的两倍加 1 秒（数值见沙箱仓库的 DockerExecutionEngine）。
     * 和用例数无关的部分（再加建删容器的余量）配在 codesandbox.timeout，这里按用例数加上后面一项；
     * 不超过判题卡死回收的时间（stale-running-minutes 减 1 分钟，0 表示不回收、不限）。
     */
    public static int readTimeoutMillis(ExecuteCodeRequest request, int baseMillis, int staleRunningMinutes) {
        Long requested = request.getTimeLimit();
        long timeLimit = requested == null || requested <= 0L
                ? SANDBOX_DEFAULT_TIME_LIMIT_MILLIS : Math.min(requested, SANDBOX_MAX_TIME_LIMIT_MILLIS);
        long caseCount = request.getCases() == null ? 0L : request.getCases().size();
        long millis = baseMillis + caseCount * (timeLimit * 2L + 1_000L + 1_000L);
        if (staleRunningMinutes > 1) {
            millis = Math.min(millis, (staleRunningMinutes - 1) * 60_000L);
        }
        return (int) Math.min(Integer.MAX_VALUE, Math.max(baseMillis, millis));
    }
}
