package com.medicare.ai.kernel;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * AI 外呼共用的 HTTP 客户端。
 *
 * <p>只创建一个 {@link HttpClient}（共享连接池与 selector 线程），避免每次调用模型/向量/重排接口
 * 都新建客户端造成的连接无法复用与线程泄漏。连接超时固定为 5 秒，读超时由各调用方按场景设置。
 */
public final class AiHttpClients {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    private static final HttpClient SHARED = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private AiHttpClients() {
    }

    public static HttpClient shared() {
        return SHARED;
    }
}
