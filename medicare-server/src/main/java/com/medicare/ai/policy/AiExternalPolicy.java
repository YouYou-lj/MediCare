package com.medicare.ai.policy;

import com.medicare.config.AiProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * AI 外发开关。
 *
 * <p>任一条件成立即视为不可用，不发起任何外部请求：
 * <ul>
 *   <li>运维关闭外发（{@code ai.external.enabled=false}）；</li>
 *   <li>未配置 {@code ai.api-key}。</li>
 * </ul>
 *
 * <p>默认关闭（ADR-007：默认态不出网）。开启后 chat / embedding / rerank 才会真实外呼；
 * 关闭时降级为本地检索，不影响系统其他功能。
 */
@Component
public class AiExternalPolicy {

    private final boolean externalEnabled;

    public AiExternalPolicy(@Value("${ai.external.enabled:false}") boolean externalEnabled) {
        this.externalEnabled = externalEnabled;
    }

    /** 外发开关本身（不含 Key 判断），供状态接口展示。 */
    public boolean isExternalEnabled() {
        return externalEnabled;
    }

    /** 是否处于降级模式：外发被关闭，或没有可用的 API Key。 */
    public boolean isDegraded(AiProperties properties) {
        return isDegraded(externalEnabled, properties.getApiKey());
    }

    /** 降级规则（静态真源）：供 controller 的运行模式探针复用，避免两处判断漂移。 */
    public static boolean isDegraded(boolean externalEnabled, String apiKey) {
        return !externalEnabled || !StringUtils.hasText(apiKey);
    }

    /** 降级原因（可读中文，直接用于响应体与页面提示）。 */
    public String degradedReason(AiProperties properties) {
        return degradedReason(externalEnabled, properties == null ? null : properties.getApiKey());
    }

    /**
     * 降级原因（静态真源）：controller 的 status 探针与 service 用同一份文案，避免两处漂移。
     *
     * @return 降级原因；{@code null} 表示可外呼
     */
    public static String degradedReason(boolean externalEnabled, String apiKey) {
        if (!externalEnabled) {
            return "AI 服务未启用";
        }
        if (!StringUtils.hasText(apiKey)) {
            return "AI 服务未完成配置";
        }
        return null;
    }
}
