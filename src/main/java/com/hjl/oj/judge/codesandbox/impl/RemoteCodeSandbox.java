package com.hjl.oj.judge.codesandbox.impl;

import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONUtil;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hjl.oj.judge.codesandbox.CodeSandbox;
import com.hjl.oj.judge.codesandbox.SandboxUnavailableException;
import com.hjl.oj.judge.codesandbox.auth.SandboxAuthSigner;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeRequest;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeResponse;
import com.hjl.oj.model.enums.ExecuteStatusEnum;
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
 *
 * <p>只有 HTTP 200、而且是执行结果（status 为执行成功、编译错误或运行错误）才返回；
 * 其他情况（连不上、超时、401、5xx、响应读不懂、沙箱报系统错误）都抛 {@link SandboxUnavailableException}，
 * 由判题把提交退回排队，不当成判题结果。
 */
@Component
public class RemoteCodeSandbox implements CodeSandbox {

    private static final String EXECUTE_CODE_PATH = "/executeCode";

    /**
     * 探活接口（不需要鉴权，沙箱进程起来了就返回 200）和它的超时：沙箱和后端在同一台机器上，2 秒还没回就当作连不上
     */
    private static final String HEALTH_PATH = "/health";

    static final int HEALTH_TIMEOUT_MILLIS = 2_000;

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

    /**
     * 请求体直接写成 UTF-8 字节（不先拼成字符串再转）：用例加起来最多 16MB，少复制一两份；不写 null 字段
     */
    private static final ObjectMapper REQUEST_MAPPER = new ObjectMapper()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    @Override
    public ExecuteCodeResponse executeCode(ExecuteCodeRequest executeCodeRequest) {
        String url = codesandboxUrl + EXECUTE_CODE_PATH;
        byte[] json;
        try {
            json = REQUEST_MAPPER.writeValueAsBytes(executeCodeRequest);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("判题请求写不成 JSON", e);
        }
        Map<String, String> authHeaders = sandboxAuthSigner.buildAuthHeaders(json);

        String responseStr;
        int status;
        // 使用 try-with-resources 确保 HTTP 连接资源被正确关闭
        try (HttpResponse response = HttpUtil.createPost(url)
                .addHeaders(authHeaders)
                .contentType("application/json;charset=UTF-8")
                .body(json)
                .setConnectionTimeout(timeout)
                .setReadTimeout(readTimeoutMillis(executeCodeRequest, timeout, staleRunningMinutes))
                .execute()) {
            status = response.getStatus();
            responseStr = response.body();
        } catch (Exception e) {
            throw new SandboxUnavailableException("沙箱连不上或超时：" + e.getMessage(), e);
        }
        return parseResponse(status, responseStr);
    }

    @Override
    public boolean isAvailable() {
        try (HttpResponse response = HttpUtil.createGet(codesandboxUrl + HEALTH_PATH)
                .setConnectionTimeout(HEALTH_TIMEOUT_MILLIS)
                .setReadTimeout(HEALTH_TIMEOUT_MILLIS)
                .execute()) {
            return response.getStatus() == 200;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 只认 HTTP 200 的执行结果；沙箱报系统错误（status 4，例如等编译名额超时、Docker 出错）也算沙箱这边的问题
     */
    static ExecuteCodeResponse parseResponse(int httpStatus, String body) {
        if (httpStatus != 200) {
            throw new SandboxUnavailableException("沙箱返回 HTTP " + httpStatus + "：" + StringUtils.abbreviate(body, 200));
        }
        if (StringUtils.isBlank(body)) {
            throw new SandboxUnavailableException("沙箱返回了空响应");
        }
        ExecuteCodeResponse response;
        try {
            response = JSONUtil.toBean(body, ExecuteCodeResponse.class);
        } catch (Exception e) {
            throw new SandboxUnavailableException("沙箱的响应读不懂：" + StringUtils.abbreviate(body, 200), e);
        }
        Integer executeStatus = response == null ? null : response.getStatus();
        boolean result = ExecuteStatusEnum.ACCEPTED.getValue().equals(executeStatus)
                || ExecuteStatusEnum.COMPILE_ERROR.getValue().equals(executeStatus)
                || ExecuteStatusEnum.RUNTIME_ERROR.getValue().equals(executeStatus);
        if (!result) {
            String message = response == null || response.getJudgeInfo() == null ? null : response.getJudgeInfo().getMessage();
            throw new SandboxUnavailableException("沙箱没有给出执行结果，status=" + executeStatus
                    + "：" + StringUtils.abbreviate(StringUtils.defaultString(message, response == null ? null : response.getMessage()), 200));
        }
        return response;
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
