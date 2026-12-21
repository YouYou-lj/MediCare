package com.medicare.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.Map;

/** 用户从 AI 候选选项中选择一个后，直接按 actionId + params 生成计划/查询结果。 */
@Data
public class AiAgentChooseRequest {

    @NotBlank(message = "动作不能为空")
    private String actionId;

    private Map<String, Object> params;

    /** 原始用户输入，用于历史记录与计划摘要。 */
    private String message;

    private String sessionId;
}
