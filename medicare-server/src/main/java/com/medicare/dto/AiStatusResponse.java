package com.medicare.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

/**
 * AI 助手运行模式：供前端在发起对话前判断服务是否可用。
 */
@Data
@Builder
@Schema(description = "AI 助手运行模式")
public class AiStatusResponse {

    @Schema(description = "运行模式：external=可调用模型；local=降级", example = "external")
    private String mode;

    @Schema(description = "配置的模型供应商", example = "bailian")
    private String provider;

    @Schema(description = "配置的模型名称", example = "qwen3.8-flash")
    private String model;

    @Schema(description = "外发开关生效值", example = "true")
    private boolean externalEnabled;

    @Schema(description = "是否已配置 AI API Key", example = "false")
    private boolean apiKeyConfigured;

    @Schema(description = "降级原因；external 模式下为 null", example = "AI 服务未启用")
    private String reason;
}
