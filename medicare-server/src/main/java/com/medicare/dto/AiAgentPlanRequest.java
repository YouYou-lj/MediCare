package com.medicare.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AiAgentPlanRequest {
    @NotBlank(message = "指令不能为空")
    @Size(max = 200, message = "指令长度不能超过200")
    private String message;

    private String sessionId;
}
