package com.medicare.ai.kernel;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.function.Supplier;

/**
 * AI 外呼的轻量重试：只对可恢复的瞬时故障（连接重置/超时、408、429、5xx）做指数退避，
 * 最多 3 次尝试；业务错误（401/403/400 等）立即失败，不浪费额度也不掩盖配置问题。
 */
@Slf4j
public final class AiHttpRetry {

    static final int MAX_ATTEMPTS = 3;
    private static final long BASE_BACKOFF_MS = 300L;

    private AiHttpRetry() {
    }

    /** 执行一次可重试的外呼（非流式）。{@code call} 必须是无副作用的模型/向量/重排请求。 */
    public static <T> T execute(Supplier<T> call) {
        for (int attempt = 1; ; attempt++) {
            try {
                return call.get();
            } catch (RuntimeException e) {
                if (attempt >= MAX_ATTEMPTS || !isTransient(e)) {
                    throw e;
                }
                log.warn("AI 外呼临时失败，第 {}/{} 次重试：{}", attempt, MAX_ATTEMPTS - 1, brief(e));
                backoff(attempt);
            }
        }
    }

    /**
     * 流式请求建连阶段的重试：只发生在尚未向客户端输出任何内容之前。
     * 重试耗尽后返回最后一次响应（可能仍是瞬时错误状态），由调用方读取错误体并提示。
     */
    public static HttpResponse<InputStream> sendForStream(HttpClient client, HttpRequest request)
            throws IOException, InterruptedException {
        for (int attempt = 1; ; attempt++) {
            HttpResponse<InputStream> response;
            try {
                response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            } catch (IOException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw e;
                }
                log.warn("AI 流式连接失败，第 {}/{} 次重试：{}", attempt, MAX_ATTEMPTS - 1, brief(e));
                sleep(attempt);
                continue;
            }
            if (!isTransientStatus(response.statusCode()) || attempt >= MAX_ATTEMPTS) {
                return response;
            }
            log.warn("AI 流式服务返回 {}，第 {}/{} 次重试", response.statusCode(), attempt, MAX_ATTEMPTS - 1);
            response.body().close();
            sleep(attempt);
        }
    }

    static boolean isTransient(RuntimeException e) {
        if (e instanceof RestClientResponseException responseException) {
            return isTransientStatus(responseException.getStatusCode().value());
        }
        return e instanceof ResourceAccessException;
    }

    static boolean isTransientStatus(int status) {
        return status == 408 || status == 429 || status >= 500;
    }

    static void backoff(int attempt) {
        try {
            sleep(attempt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("AI 外呼重试被中断", e);
        }
    }

    private static void sleep(int attempt) throws InterruptedException {
        Thread.sleep(BASE_BACKOFF_MS * (1L << (attempt - 1)));
    }

    private static String brief(Throwable e) {
        String message = e.getMessage();
        return message == null ? e.getClass().getSimpleName()
                : message.length() <= 160 ? message : message.substring(0, 160);
    }
}
