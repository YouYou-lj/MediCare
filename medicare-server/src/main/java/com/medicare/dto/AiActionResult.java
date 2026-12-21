package com.medicare.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
@Schema(description = "AI 助手动作执行结果")
public class AiActionResult {

    private String action;
    private boolean executed;
    private Long targetId;
    private String message;
    private String route;
}
