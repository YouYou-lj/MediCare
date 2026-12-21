package com.medicare.ai.policy;

import com.medicare.config.AiProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

/**
 * AI 能力的统一判定：状态探针、对话、知识库检索/索引必须用同一套规则，
 * 避免「状态显示可用、对话却降级」的口径漂移。
 */
@Component
@RequiredArgsConstructor
public class AiAvailability {

    /** 走 OpenAI 兼容协议的服务提供方（compose 默认值 bailian-maas 同样兼容）。 */
    private static final Set<String> COMPATIBLE_PROVIDERS =
            Set.of("openai", "bailian", "bailian-maas", "dashscope", "alibaba");

    private final AiProperties aiProperties;
    private final AiExternalPolicy externalPolicy;

    public static boolean isOpenAiCompatibleProvider(String provider) {
        if (provider == null) {
            return false;
        }
        return COMPATIBLE_PROVIDERS.contains(provider.trim().toLowerCase(Locale.ROOT));
    }

    public String provider() {
        return aiProperties.getProvider() == null
                ? "" : aiProperties.getProvider().trim().toLowerCase(Locale.ROOT);
    }

    /** 对话/嵌入外呼的降级原因（可读中文）；{@code null} 表示可外呼。 */
    public String degradedReason() {
        String reason = externalPolicy.degradedReason(aiProperties);
        if (reason != null) {
            return reason;
        }
        if (!isOpenAiCompatibleProvider(provider())) {
            return "AI 服务未就绪：当前提供方不支持 OpenAI 兼容协议";
        }
        return null;
    }

    public boolean isDegraded() {
        return degradedReason() != null;
    }
}
