package com.medicare.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class AiAgentConfirmRequest {
    @NotBlank(message = "计划不能为空")
    private String planId;

    @NotNull(message = "药品不能为空")
    private Long medicineId;
}
