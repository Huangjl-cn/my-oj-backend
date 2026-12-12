package com.hjl.oj.ai.model;

import com.hjl.oj.ai.config.AiProperties;
import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 模型都用同一个 HttpClient：本机起一个假的 OpenAI 兼容接口，普通调用和流式调用都走得通
 */
class DeepSeekChatModelProviderTest {

    private static final Pattern STREAM = Pattern.compile("\"stream\"\\s*:\\s*true");

    private HttpServer server;

    private final AtomicInteger requests = new AtomicInteger();

    private DeepSeekChatModelProvider provider;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            requests.incrementAndGet();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] response;
            if (STREAM.matcher(body).find()) {
                exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                response = ("data: {\"id\":\"1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"m\","
                        + "\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"流\"}}]}\n\n"
                        + "data: {\"id\":\"1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"m\","
                        + "\"choices\":[{\"index\":0,\"delta\":{\"content\":\"式\"},\"finish_reason\":\"stop\"}]}\n\n"
                        + "data: [DONE]\n\n").getBytes(StandardCharsets.UTF_8);
            } else {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                response = ("{\"id\":\"1\",\"object\":\"chat.completion\",\"created\":1,\"model\":\"m\","
                        + "\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"你好\"},"
                        + "\"finish_reason\":\"stop\"}],"
                        + "\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":2,\"total_tokens\":5}}")
                        .getBytes(StandardCharsets.UTF_8);
            }
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(response);
            }
        });
        server.start();
        AiProperties.DeepSeek deepSeek = new AiProperties.DeepSeek();
        deepSeek.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        provider = new DeepSeekChatModelProvider(deepSeek);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void everyModelSharesOneHttpClient() throws Exception {
        SharedHttpClientBuilder builder = new SharedHttpClientBuilder(provider.httpClient());

        assertSame(provider.httpClient(), delegateOf(builder.build()));
        assertSame(provider.httpClient(), delegateOf(new SharedHttpClientBuilder(provider.httpClient()).build()));
    }

    @Test
    void plainAndStreamingCallsWork() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertEquals("你好", provider.chatModel(options()).chat("hi"));
        }
        CompletableFuture<String> streamed = new CompletableFuture<>();
        provider.streamingChatModel(options()).chat("hi", new StreamingChatResponseHandler() {
            @Override
            public void onPartialResponse(String partialResponse) {
            }

            @Override
            public void onCompleteResponse(ChatResponse completeResponse) {
                streamed.complete(completeResponse.aiMessage().text());
            }

            @Override
            public void onError(Throwable error) {
                streamed.completeExceptionally(error);
            }
        });

        assertEquals("流式", streamed.get(10, TimeUnit.SECONDS));
        assertEquals(4, requests.get());
    }

    private static ChatModelOptions options() {
        return new ChatModelOptions("sk-test", "deepseek-flash", "test", ThinkingEffort.NONE, false, List.of());
    }

    /**
     * LangChain4j 的 JdkHttpClient 底下那个 java.net.http.HttpClient
     */
    private static Object delegateOf(dev.langchain4j.http.client.HttpClient client) throws Exception {
        Field field = client.getClass().getDeclaredField("delegate");
        field.setAccessible(true);
        return field.get(client);
    }
}
