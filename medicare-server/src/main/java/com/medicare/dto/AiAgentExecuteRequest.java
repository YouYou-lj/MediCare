package com.medicare.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

import java.util.Map;

@Data
public class AiAgentExecuteRequest {
    @NotBlank(message = "计划不能为空")
    private String planId;

    @NotBlank(message = "执行方式不能为空")
    @Pattern(regexp = "visible|silent", message = "执行方式只能是 visible 或 silent")
    private String mode;

    private String sessionId;

    /**
     * 用户在 AI 操作表单里修改后的字段值（可选）。
     * <p>服务端会按动作目录重新校验类型/必填/权限，而不是直接信任前端；
     * 未传的字段沿用计划里的值。
     */
    private Map<String, Object> params;
}
