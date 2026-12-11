package com.hjl.oj.ai.model;

import dev.langchain4j.http.client.HttpClient;
import dev.langchain4j.http.client.HttpClientBuilder;
import dev.langchain4j.http.client.jdk.JdkHttpClient;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.time.Duration;
import java.util.concurrent.Executor;

/**
 * 让 LangChain4j 的模型都用同一个 JDK HttpClient（一个连接池、一组线程）。
 *
 * <p>LangChain4j 每建一个模型就新建一个 HttpClient，各带一个 selector 线程和一个线程池，要等 GC 才回收；陪练每次请求
 * 都按用户的 Key 新建模型，调用多了线程就越积越多，每次还要重新建连接、握手。这里每个模型拿到的仍是自己的
 * {@link JdkHttpClient}（读超时按这次设置的来），底下的 HttpClient 是同一个。连接超时由共用的 HttpClient 定，
 * 模型里设的连接超时不起作用。
 *
 * <p>每个模型要用一个新的实例（OpenAI 的客户端会改它的超时设置），{@link #build()} 很便宜。
 */
public class SharedHttpClientBuilder implements HttpClientBuilder {

    private final java.net.http.HttpClient shared;

    private Duration connectTimeout;

    private Duration readTimeout;

    public SharedHttpClientBuilder(java.net.http.HttpClient shared) {
        this.shared = shared;
    }

    @Override
    public Duration connectTimeout() {
        return connectTimeout;
    }

    @Override
    public SharedHttpClientBuilder connectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
        return this;
    }

    @Override
    public Duration readTimeout() {
        return readTimeout;
    }

    @Override
    public SharedHttpClientBuilder readTimeout(Duration readTimeout) {
        this.readTimeout = readTimeout;
        return this;
    }

    @Override
    public HttpClient build() {
        return JdkHttpClient.builder()
                .httpClientBuilder(new Fixed(shared))
                .readTimeout(readTimeout)
                .build();
    }

    /**
     * 不管怎么设置，build 都交出同一个 HttpClient
     */
    static final class Fixed implements java.net.http.HttpClient.Builder {

        private final java.net.http.HttpClient client;

        Fixed(java.net.http.HttpClient client) {
            this.client = client;
        }

        @Override
        public java.net.http.HttpClient.Builder cookieHandler(CookieHandler cookieHandler) {
            return this;
        }

        @Override
        public java.net.http.HttpClient.Builder connectTimeout(Duration duration) {
            return this;
        }

        @Override
        public java.net.http.HttpClient.Builder sslContext(SSLContext sslContext) {
            return this;
        }

        @Override
        public java.net.http.HttpClient.Builder sslParameters(SSLParameters sslParameters) {
            return this;
        }

        @Override
        public java.net.http.HttpClient.Builder executor(Executor executor) {
            return this;
        }

        @Override
        public java.net.http.HttpClient.Builder followRedirects(java.net.http.HttpClient.Redirect policy) {
            return this;
        }

        @Override
        public java.net.http.HttpClient.Builder version(java.net.http.HttpClient.Version version) {
            return this;
        }

        @Override
        public java.net.http.HttpClient.Builder priority(int priority) {
            return this;
        }

        @Override
        public java.net.http.HttpClient.Builder proxy(ProxySelector proxySelector) {
            return this;
        }

        @Override
        public java.net.http.HttpClient.Builder authenticator(Authenticator authenticator) {
            return this;
        }

        @Override
        public java.net.http.HttpClient build() {
            return client;
        }
    }
}
