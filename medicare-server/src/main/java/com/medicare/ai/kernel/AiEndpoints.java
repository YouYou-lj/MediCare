package com.medicare.ai.kernel;

import java.net.URI;
import java.util.Locale;
import java.util.Map;

/**
 * AI 外呼端点与请求参数的统一规范化。
 *
 * <p>DashScope 工作空间（*.aliyuncs.com）的 OpenAI 兼容协议根路径是 {@code /compatible-mode/v1}，
 * 而控制台给出的常见根地址是 {@code /api/v1}（原生协议路径，直接拼 {@code /chat/completions} 会 404）。
 * 这里自动把 DashScope 的 {@code /api/v1} 对齐到 {@code /compatible-mode/v1}，调用方不再各自拼 URL。
 */
public final class AiEndpoints {

    private static final String DEFAULT_BASE = "https://dashscope.aliyuncs.com/compatible-mode/v1";
    private static final String DASHSCOPE_NATIVE_PATH = "/api/v1";
    private static final String DASHSCOPE_COMPATIBLE_PATH = "/compatible-mode/v1";

    private AiEndpoints() {
    }

    /** OpenAI 兼容协议根地址：去掉尾部斜杠；DashScope 的 /api/v1 自动对齐到 /compatible-mode/v1。 */
    public static String compatibleBase(String baseUrl) {
        String url = trimTrailingSlash(baseUrl);
        if (url.isEmpty()) {
            return DEFAULT_BASE;
        }
        if (!isDashScope(url)) {
            return url;
        }
        int pathStart = url.indexOf('/', url.indexOf("://") + 3);
        if (pathStart < 0) {
            return url + DASHSCOPE_COMPATIBLE_PATH;
        }
        String path = url.substring(pathStart);
        if (path.equals(DASHSCOPE_NATIVE_PATH) || path.startsWith(DASHSCOPE_NATIVE_PATH + "/")) {
            return url.substring(0, pathStart) + DASHSCOPE_COMPATIBLE_PATH + path.substring(DASHSCOPE_NATIVE_PATH.length());
        }
        return url;
    }

    /** 对话补全的完整端点。 */
    public static String chatCompletions(String baseUrl) {
        return compatibleBase(baseUrl) + "/chat/completions";
    }

    /**
     * 向量化端点：未配置 AI_EMBEDDING_URL 时沿用兼容根地址；配置可以是根地址或完整 /embeddings 地址，
     * 同样兼容 DashScope 的 /api/v1 写法。
     */
    public static String embeddingEndpoint(String baseUrl, String embeddingUrl) {
        if (embeddingUrl == null || embeddingUrl.isBlank()) {
            return compatibleBase(baseUrl) + "/embeddings";
        }
        String url = compatibleBase(embeddingUrl);
        return url.endsWith("/embeddings") ? url : url + "/embeddings";
    }

    /** 是否 DashScope 端点（aliyuncs.com 及其子域）。 */
    public static boolean isDashScope(String url) {
        try {
            String host = URI.create(url).getHost();
            if (host == null) {
                return false;
            }
            String lower = host.toLowerCase(Locale.ROOT);
            return lower.equals("aliyuncs.com") || lower.endsWith(".aliyuncs.com");
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * 混合推理模型（deepseek-v4.1-flash / qwen3 系列）在 DashScope 上默认先输出思考过程；
     * 智能问答与结构化规划不需要长思考，关闭后首字延迟与总耗时明显下降。
     * 非 DashScope 提供方不发送该扩展字段，避免不认识它的服务端报 400。
     */
    public static void applyThinkingOption(Map<String, Object> body, String baseUrl, boolean enableThinking) {
        if (isDashScope(compatibleBase(baseUrl))) {
            body.put("enable_thinking", enableThinking);
        }
    }

    public static String trimTrailingSlash(String value) {
        String url = value == null ? "" : value.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }
}
