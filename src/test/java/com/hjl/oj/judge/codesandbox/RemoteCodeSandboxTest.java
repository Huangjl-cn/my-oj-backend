package com.hjl.oj.judge.codesandbox;

import cn.hutool.crypto.digest.DigestUtil;
import com.hjl.oj.judge.codesandbox.auth.SandboxAuthSigner;
import com.hjl.oj.judge.codesandbox.impl.RemoteCodeSandbox;
import com.hjl.oj.judge.codesandbox.model.ExecuteCaseRequest;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeRequest;
import com.hjl.oj.judge.codesandbox.model.ExecuteCodeResponse;
import com.hjl.oj.model.enums.QuestionSubmitLanguageEnum;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.InetSocketAddress;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class RemoteCodeSandboxTest {

    private static SandboxAuthSigner newTestSigner() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return new SandboxAuthSigner("sandbox-key-test", generator.generateKeyPair().getPrivate());
    }

    @Test
    void executeCodePostsSignedCasesToExecuteCodeEndpoint() throws Exception {
        AtomicInteger requestCount = new AtomicInteger();
        AtomicReference<Headers> requestHeaders = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ExecutorService serverExecutor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(serverExecutor);
        server.createContext("/executeCode", exchange -> {
            requestCount.incrementAndGet();
            requestHeaders.set(exchange.getRequestHeaders());
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = ("{\"outputList\":[\"1\"],\"message\":\"ok\",\"status\":1,"
                    + "\"judgeInfo\":{\"message\":\"Accepted\",\"memory\":1,\"time\":1}}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();

        try {
            RemoteCodeSandbox codeSandbox = new RemoteCodeSandbox();
            ReflectionTestUtils.setField(codeSandbox, "codesandboxUrl",
                    "http://127.0.0.1:" + server.getAddress().getPort());
            ReflectionTestUtils.setField(codeSandbox, "timeout", 1_000);
            ReflectionTestUtils.setField(codeSandbox, "sandboxAuthSigner", newTestSigner());
            ExecuteCodeRequest request = ExecuteCodeRequest.builder()
                    .code("print(input())")
                    .language(QuestionSubmitLanguageEnum.PYTHON.getValue())
                    .cases(List.of(ExecuteCaseRequest.builder().input("1\n").build()))
                    .build();

            ExecuteCodeResponse response = codeSandbox.executeCode(request);

            assertEquals(List.of("1"), response.getOutputList());
            assertEquals(1, requestCount.get());
            assertEquals("sandbox-key-test", requestHeaders.get().getFirst(SandboxAuthSigner.HEADER_KEY_ID));
            assertNotNull(requestHeaders.get().getFirst(SandboxAuthSigner.HEADER_TIMESTAMP));
            assertNotNull(requestHeaders.get().getFirst(SandboxAuthSigner.HEADER_NONCE));
            assertNotNull(requestHeaders.get().getFirst(SandboxAuthSigner.HEADER_SIGNATURE));
            assertTrue(requestBody.get().contains("\"cases\":[{\"input\":\"1\\n\"}]"));
            // 用例的输入走标准输入，不再用命令行参数，也不用更早的 inputList
            assertFalse(requestBody.get().contains("\"args\""));
            assertFalse(requestBody.get().contains("inputList"));
            // 请求体直接写成字节：要标明是 JSON；没设的字段（时间、内存上限）不写，沙箱用默认值
            assertTrue(requestHeaders.get().getFirst("Content-Type").startsWith("application/json"));
            assertFalse(requestBody.get().contains("null"));
            assertFalse(requestBody.get().contains("memoryLimit"));
        } finally {
            server.stop(0);
            serverExecutor.close();
        }
    }

    @Test
    void executeCodeThrowsWhenSandboxTimesOut() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ExecutorService serverExecutor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(serverExecutor);
        server.createContext("/executeCode", exchange -> {
            try {
                Thread.sleep(500);
                byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            } catch (Exception ignored) {
                // The client closes the connection after its read timeout.
            } finally {
                exchange.close();
            }
        });
        server.start();

        try {
            RemoteCodeSandbox codeSandbox = new RemoteCodeSandbox();
            ReflectionTestUtils.setField(codeSandbox, "codesandboxUrl",
                    "http://127.0.0.1:" + server.getAddress().getPort());
            ReflectionTestUtils.setField(codeSandbox, "timeout", 100);
            ReflectionTestUtils.setField(codeSandbox, "sandboxAuthSigner", newTestSigner());
            // 没有用例时读取超时就是配置的 timeout（有用例时会按用例数加上墙钟上限）
            ExecuteCodeRequest request = ExecuteCodeRequest.builder()
                    .code("class Main {}")
                    .language(QuestionSubmitLanguageEnum.JAVA.getValue())
                    .cases(List.of())
                    .build();

            // 超时是沙箱这边的问题：判题会把提交退回排队，不当成判题结果
            assertThrows(SandboxUnavailableException.class, () -> codeSandbox.executeCode(request));
        } finally {
            server.stop(0);
            serverExecutor.close();
        }
    }

    @Test
    void executeCodeThrowsWhenSandboxAnswersWithAnHttpError() throws Exception {
        // 以前把 503 的响应体当执行结果，判成「答案错误、没有输出」
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ExecutorService serverExecutor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(serverExecutor);
        server.createContext("/executeCode", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] response = "{\"code\":503,\"message\":\"busy\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(503, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            RemoteCodeSandbox codeSandbox = new RemoteCodeSandbox();
            ReflectionTestUtils.setField(codeSandbox, "codesandboxUrl",
                    "http://127.0.0.1:" + server.getAddress().getPort());
            ReflectionTestUtils.setField(codeSandbox, "timeout", 2000);
            ReflectionTestUtils.setField(codeSandbox, "sandboxAuthSigner", newTestSigner());
            ExecuteCodeRequest request = ExecuteCodeRequest.builder()
                    .code("class Main {}")
                    .language(QuestionSubmitLanguageEnum.JAVA.getValue())
                    .cases(List.of())
                    .build();

            SandboxUnavailableException exception = assertThrows(SandboxUnavailableException.class,
                    () -> codeSandbox.executeCode(request));
            assertTrue(exception.getMessage().contains("503"), exception.getMessage());
        } finally {
            server.stop(0);
            serverExecutor.close();
        }
    }

    @Test
    void executeCodeThrowsWhenSandboxIsDown() throws Exception {
        // 找一个没人监听的端口
        int port;
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        RemoteCodeSandbox codeSandbox = new RemoteCodeSandbox();
        ReflectionTestUtils.setField(codeSandbox, "codesandboxUrl", "http://127.0.0.1:" + port);
        ReflectionTestUtils.setField(codeSandbox, "timeout", 2000);
        ReflectionTestUtils.setField(codeSandbox, "sandboxAuthSigner", newTestSigner());
        ExecuteCodeRequest request = ExecuteCodeRequest.builder()
                .code("class Main {}")
                .language(QuestionSubmitLanguageEnum.JAVA.getValue())
                .cases(List.of())
                .build();

        assertThrows(SandboxUnavailableException.class, () -> codeSandbox.executeCode(request));
    }

    @Test
    void isAvailableAsksTheHealthEndpoint() throws Exception {
        AtomicInteger healthStatus = new AtomicInteger(200);
        AtomicInteger healthCalls = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ExecutorService serverExecutor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(serverExecutor);
        server.createContext("/health", exchange -> {
            healthCalls.incrementAndGet();
            assertEquals("GET", exchange.getRequestMethod());
            byte[] response = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(healthStatus.get(), response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        int port = server.getAddress().getPort();
        try {
            RemoteCodeSandbox codeSandbox = new RemoteCodeSandbox();
            ReflectionTestUtils.setField(codeSandbox, "codesandboxUrl", "http://127.0.0.1:" + port);

            assertTrue(codeSandbox.isAvailable());
            healthStatus.set(503);
            assertFalse(codeSandbox.isAvailable());
            assertEquals(2, healthCalls.get());
        } finally {
            server.stop(0);
            serverExecutor.close();
        }

        // 停了（端口没人听）：连不上，不抛异常
        RemoteCodeSandbox stopped = new RemoteCodeSandbox();
        ReflectionTestUtils.setField(stopped, "codesandboxUrl", "http://127.0.0.1:" + port);
        assertFalse(stopped.isAvailable());
    }

    @Test
    void readTimeoutCoversEveryCaseUpToTheStaleJudgeLimit() {
        ExecuteCodeRequest nineteenCases = ExecuteCodeRequest.builder()
                .cases(Collections.nCopies(19, ExecuteCaseRequest.builder().input("1\n").build()))
                .timeLimit(5_000L)
                .build();
        // 70 秒 + 19 × (5 秒 × 2 + 1 秒 + 1 秒)
        assertEquals(70_000 + 19 * 12_000, RemoteCodeSandbox.readTimeoutMillis(nineteenCases, 70_000, 10));

        // 没带时间上限按沙箱默认的 8 秒，超过沙箱上限的按 10 秒算
        ExecuteCodeRequest oneCase = ExecuteCodeRequest.builder()
                .cases(List.of(ExecuteCaseRequest.builder().input("1\n").build()))
                .build();
        assertEquals(70_000 + 18_000, RemoteCodeSandbox.readTimeoutMillis(oneCase, 70_000, 10));
        oneCase.setTimeLimit(60_000L);
        assertEquals(70_000 + 22_000, RemoteCodeSandbox.readTimeoutMillis(oneCase, 70_000, 10));

        // 不超过判题卡死回收的时间（减 1 分钟），回收关闭时不限
        ExecuteCodeRequest manyCases = ExecuteCodeRequest.builder()
                .cases(Collections.nCopies(200, ExecuteCaseRequest.builder().input("1\n").build()))
                .timeLimit(10_000L)
                .build();
        assertEquals(9 * 60_000, RemoteCodeSandbox.readTimeoutMillis(manyCases, 70_000, 10));
        assertEquals(70_000 + 200 * 22_000, RemoteCodeSandbox.readTimeoutMillis(manyCases, 70_000, 0));
    }

    private static final String RESULT = "{\"outputList\":[\"1\",\"2\"],\"message\":\"ok\",\"status\":1,"
            + "\"judgeInfo\":{\"message\":\"Accepted\",\"memory\":1,\"time\":1}}";

    private static void answer(com.sun.net.httpserver.HttpExchange exchange, int status, String body) throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static RemoteCodeSandbox sandboxAt(HttpServer server) throws Exception {
        RemoteCodeSandbox codeSandbox = new RemoteCodeSandbox();
        ReflectionTestUtils.setField(codeSandbox, "codesandboxUrl", "http://127.0.0.1:" + server.getAddress().getPort());
        ReflectionTestUtils.setField(codeSandbox, "timeout", 1_000);
        ReflectionTestUtils.setField(codeSandbox, "sandboxAuthSigner", newTestSigner());
        return codeSandbox;
    }

    /**
     * 两个用例都只带指纹，输入原文现取（记下取了几次）
     */
    private static ExecuteCodeRequest hashOnlyRequest(AtomicInteger loads) {
        return ExecuteCodeRequest.builder()
                .code("print(input())")
                .language(QuestionSubmitLanguageEnum.PYTHON.getValue())
                .cases(List.of(
                        ExecuteCaseRequest.builder().inputHash(DigestUtil.sha256Hex("a\n"))
                                .inputSource(() -> { loads.incrementAndGet(); return "a\n"; }).build(),
                        ExecuteCaseRequest.builder().inputHash(DigestUtil.sha256Hex("b\n"))
                                .inputSource(() -> { loads.incrementAndGet(); return "b\n"; }).build()))
                .build();
    }

    @Test
    void hashOnlyCasesGoToV2AndOnlyTheMissingInputsAreSent() throws Exception {
        List<String> bodies = new java.util.concurrent.CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v2/executeCode", exchange -> {
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if (bodies.size() == 1) {
                answer(exchange, 409, "{\"missing\":[\"" + DigestUtil.sha256Hex("b\n") + "\"]}");
            } else {
                answer(exchange, 200, RESULT);
            }
        });
        server.start();
        try {
            AtomicInteger loads = new AtomicInteger();

            ExecuteCodeResponse response = sandboxAt(server).executeCode(hashOnlyRequest(loads));

            assertEquals(List.of("1", "2"), response.getOutputList());
            assertEquals(2, bodies.size());
            // 第一次只有指纹
            assertFalse(bodies.get(0).contains("\"input\""));
            // 第二次只补沙箱缺的那个，指纹按原文重算；a 没取过原文
            assertTrue(bodies.get(1).contains("\"input\":\"b\\n\",\"inputHash\":\"" + DigestUtil.sha256Hex("b\n") + "\""));
            assertFalse(bodies.get(1).contains("a\\n"));
            assertEquals(1, loads.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void anOldSandboxWithoutV2GetsEveryInputOverV1AndIsNotAskedAgainForAWhile() throws Exception {
        AtomicInteger v2Calls = new AtomicInteger();
        List<String> v1Bodies = new java.util.concurrent.CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v2/executeCode", exchange -> {
            v2Calls.incrementAndGet();
            answer(exchange, 404, "{\"status\":404,\"error\":\"Not Found\"}");
        });
        server.createContext("/executeCode", exchange -> {
            v1Bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            answer(exchange, 200, RESULT);
        });
        server.start();
        try {
            RemoteCodeSandbox codeSandbox = sandboxAt(server);

            codeSandbox.executeCode(hashOnlyRequest(new AtomicInteger()));
            codeSandbox.executeCode(hashOnlyRequest(new AtomicInteger()));

            assertEquals(1, v2Calls.get());
            assertEquals(2, v1Bodies.size());
            for (String body : v1Bodies) {
                // 旧沙箱拿到全部原文，不会拿空输入跑
                assertTrue(body.contains("\"cases\":[{\"input\":\"a\\n\"},{\"input\":\"b\\n\"}]"), body);
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void casesThatAlreadyCarryTheirInputStillUseV1() throws Exception {
        AtomicInteger v1Calls = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/executeCode", exchange -> {
            v1Calls.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            answer(exchange, 200, RESULT);
        });
        server.start();
        try {
            sandboxAt(server).executeCode(ExecuteCodeRequest.builder()
                    .code("print(input())")
                    .language(QuestionSubmitLanguageEnum.PYTHON.getValue())
                    .cases(List.of(ExecuteCaseRequest.builder().input("1\n").build()))
                    .build());
            assertEquals(1, v1Calls.get());
        } finally {
            server.stop(0);
        }
    }
}
