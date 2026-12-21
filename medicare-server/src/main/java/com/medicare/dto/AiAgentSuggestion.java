package com.medicare.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 查询无结果时的建议动作（例如「没有该规格，是否添加？」）。
 *
 * <p>前端把它渲染成按钮；用户点击后发送 {@code message}（如「需要」）给规划器，
 * 由服务端结合 pending 上下文生成可执行计划，避免前端自己拼动作参数。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiAgentSuggestion {

    private String actionId;
    private String label;
    private String message;
    private Map<String, Object> params;
}
